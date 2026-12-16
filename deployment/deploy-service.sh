#!/usr/bin/env bash
set -Eeuo pipefail

service="${1:-}"
image_tag="${2:-}"
registry_username="${3:-}"
deploy_root="${PUNVENT_DEPLOY_ROOT:-/opt/punvent}"
stack_root="${deploy_root}/stack"

if [[ "$service" != "api-gateway" && "$service" != "punvent-service" && "$service" != "nginx" ]]; then
  echo "Servicio no permitido: ${service}" >&2
  exit 2
fi

if [[ ! "$image_tag" =~ ^sha-[0-9a-f]{40}$ && "$image_tag" != "production" ]]; then
  echo "Etiqueta de imagen invalida" >&2
  exit 2
fi

if [[ ! "$deploy_root" =~ ^/[A-Za-z0-9._/-]+$ ]]; then
  echo "Ruta de despliegue invalida" >&2
  exit 2
fi

if [[ ! "$registry_username" =~ ^[A-Za-z0-9][A-Za-z0-9-]{0,38}$ ]]; then
  echo "Usuario de GHCR invalido" >&2
  exit 2
fi

cd "$stack_root"

compose_env="./config/compose.production.env"
case "$service" in
  api-gateway)
    runtime_env="./config/api-gateway.production.env"
    image_variable="API_GATEWAY_IMAGE_TAG"
    ;;
  punvent-service)
    runtime_env="./config/punvent-service.production.env"
    image_variable="PUNVENT_SERVICE_IMAGE_TAG"
    ;;
  nginx)
    runtime_env=""
    image_variable="NGINX_IMAGE_TAG"
    ;;
esac

[[ -s "$compose_env" ]] || { echo "No existe ${compose_env}" >&2; exit 1; }
if [[ -n "$runtime_env" ]]; then
  [[ -s "$runtime_env" ]] || { echo "No existe ${runtime_env}" >&2; exit 1; }
fi
command -v docker >/dev/null || { echo "Docker no esta instalado" >&2; exit 1; }
command -v flock >/dev/null || { echo "flock no esta instalado" >&2; exit 1; }
command -v mktemp >/dev/null || { echo "mktemp no esta instalado" >&2; exit 1; }

exec 9>"${stack_root}/.deploy.lock"
flock -w 900 9 || { echo "Otro despliegue conserva el bloqueo" >&2; exit 1; }

docker_config="$(mktemp -d /tmp/punvent-docker-auth.XXXXXX)"
cleanup_registry_auth() {
  if [[ "$docker_config" == /tmp/punvent-docker-auth.* && -d "$docker_config" ]]; then
    rm -rf -- "$docker_config"
  fi
}
trap cleanup_registry_auth EXIT
chmod 700 "$docker_config"
export DOCKER_CONFIG="$docker_config"

# El token temporal llega por la entrada estandar y no se guarda en una variable.
docker login ghcr.io --username "$registry_username" --password-stdin >/dev/null

compose=(
  docker compose
  --env-file "$compose_env"
  -f compose.yaml
  -f compose.production.yaml
)

previous_container="$("${compose[@]}" ps -q "$service" 2>/dev/null || true)"
previous_image=""
if [[ -n "$previous_container" ]]; then
  previous_image="$(docker inspect --format '{{.Config.Image}}' "$previous_container" 2>/dev/null || true)"
fi

export "${image_variable}=${image_tag}"

"${compose[@]}" config --quiet
"${compose[@]}" pull "$service"
"${compose[@]}" up -d --no-deps --no-build "$service"

wait_for_health() {
  local target_service="$1"
  local container_id state health

  for _ in $(seq 1 36); do
    container_id="$("${compose[@]}" ps -q "$target_service" 2>/dev/null || true)"
    if [[ -n "$container_id" ]]; then
      state="$(docker inspect --format '{{.State.Status}}' "$container_id" 2>/dev/null || true)"
      health="$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$container_id" 2>/dev/null || true)"
      if [[ "$state" == "running" && "$health" == "healthy" ]]; then
        return 0
      fi
      if [[ "$state" == "exited" || "$state" == "dead" || "$health" == "unhealthy" ]]; then
        return 1
      fi
    fi
    sleep 5
  done
  return 1
}

if wait_for_health "$service"; then
  "${compose[@]}" ps "$service"
  echo "Despliegue saludable: ${service}:${image_tag}"
  exit 0
fi

echo "El contenedor nuevo no alcanzo un estado saludable" >&2
"${compose[@]}" logs --tail=100 "$service" >&2 || true

if [[ -n "$previous_image" && "$previous_image" == *:* ]]; then
  previous_tag="${previous_image##*:}"
  if [[ "$previous_tag" =~ ^sha-[0-9a-f]{40}$ || "$previous_tag" == "production" ]]; then
    echo "Intentando restaurar la imagen anterior" >&2
    export "${image_variable}=${previous_tag}"
    "${compose[@]}" up -d --no-deps --no-build "$service" || true
    wait_for_health "$service" || true
  fi
fi

exit 1
