#!/usr/bin/env bash
set -Eeuo pipefail

output_file="${1:?Indica la ruta del archivo de salida}"

required=(
  KEYCLOAK_ISSUER_URI
  KEYCLOAK_JWK_SET_URI
  KEYCLOAK_GATEWAY_AUDIENCE
  JWT_SECRET
  JWT_ISSUER
  JWT_AUDIENCE
  PUNVENT_SERVICE_URL
  PUNVENT_WEBSOCKET_URL
)

for name in "${required[@]}"; do
  if [[ -z "${!name:-}" ]]; then
    echo "Falta la variable requerida: ${name}" >&2
    exit 1
  fi
done

if (( ${#JWT_SECRET} < 32 )); then
  echo "JWT_SECRET debe tener al menos 32 caracteres" >&2
  exit 1
fi

quote_env_value() {
  local value="$1"
  if [[ "$value" == *$'\n'* || "$value" == *$'\r'* ]]; then
    echo "Los valores de ambiente no pueden contener saltos de linea" >&2
    exit 1
  fi
  value="${value//\\/\\\\}"
  value="${value//\"/\\\"}"
  printf '"%s"' "$value"
}

write_env() {
  local key="$1"
  local value="$2"
  printf '%s=%s\n' "$key" "$(quote_env_value "$value")"
}

mkdir -p "$(dirname "$output_file")"
umask 077
temporary_file="$(mktemp "${output_file}.XXXXXX")"
trap 'rm -f "$temporary_file"' EXIT

{
  write_env SPRING_PROFILES_ACTIVE production
  write_env KEYCLOAK_ISSUER_URI "$KEYCLOAK_ISSUER_URI"
  write_env KEYCLOAK_JWK_SET_URI "$KEYCLOAK_JWK_SET_URI"
  write_env KEYCLOAK_GATEWAY_AUDIENCE "$KEYCLOAK_GATEWAY_AUDIENCE"
  write_env JWT_SECRET "$JWT_SECRET"
  write_env JWT_ISSUER "$JWT_ISSUER"
  write_env JWT_AUDIENCE "$JWT_AUDIENCE"
  write_env PUNVENT_SERVICE_URL "$PUNVENT_SERVICE_URL"
  write_env PUNVENT_WEBSOCKET_URL "$PUNVENT_WEBSOCKET_URL"
} > "$temporary_file"

chmod 600 "$temporary_file"
mv -f "$temporary_file" "$output_file"
trap - EXIT

echo "Archivo productivo del API Gateway generado sin mostrar secretos"
