# Despliegue productivo

## Politica de ramas

- Los cambios se preparan en `staging`; un `push` a esa rama no despliega.
- Un Pull Request hacia `main` solo compila y ejecuta pruebas.
- El despliegue productivo se ejecuta unicamente por un `push` a `main`,
  normalmente al aceptar el Pull Request.

El flujo `.github/workflows/deploy-production.yml` compila con Java 25 y publica
dos imagenes inmutables en GHCR: `api-gateway-punvent` y `punvent-nginx`.
Tambien genera el archivo productivo desde GitHub Actions y lo copia por SCP.
Primero llega a `/tmp` y a continuacion se instala con
permiso `600` en `/opt/punvent/config/api-gateway.production.env`. Docker
Compose utiliza esta ultima ruta, no la temporal.

La definicion compartida de los tres contenedores pertenece al repositorio
`punvent-infrastructure`. Su flujo instala `compose.yaml` y
`compose.production.yaml` en `/opt/punvent`. Este repositorio instala solamente
la configuracion propia del API Gateway y el guion de despliegue; despues
despliega el API Gateway y NGINX/WAF.

La etiqueta `production` solo se actualiza despues de que el contenedor supera
la comprobacion de salud.

## Secrets del repositorio

- `JWT_SECRET`: debe coincidir con el configurado en `punvent-service`.
- `VM_SSH_PRIVATE_KEY`: llave privada exclusiva del usuario de despliegue.
- `VM_SSH_KNOWN_HOSTS`: huella SSH verificada de la VM.

No se necesitan claves de acceso de AWS ni un usuario IAM. La conexion se hace
directamente por SSH con una llave exclusiva para despliegue.

No se requiere un token permanente para GHCR. El flujo utiliza el
`GITHUB_TOKEN` temporal que GitHub crea automaticamente para cada ejecucion y
elimina la autenticacion de Docker al terminar el despliegue.

## Variables del repositorio

Obligatorias:

- `VM_HOST`
- `VM_USER`

Opcionales:

- `VM_SSH_PORT` (por defecto `22`)
- `VM_DEPLOY_ROOT` (por defecto `/opt/punvent`)
- `JWT_ISSUER` (por defecto `punvent-service`)
- `JWT_AUDIENCE` (por defecto `punvent-api`)
- `PUNVENT_SERVICE_URL` (por defecto `http://punvent-service:3031`)
- `PUNVENT_WEBSOCKET_URL` (por defecto `ws://punvent-service:3031`)

La VM debe tener Docker Compose 2.24 o posterior, acceso de lectura a GHCR y los archivos
`/opt/punvent/compose.yaml`, `/opt/punvent/compose.production.yaml` y
`/opt/punvent/config/compose.production.env`.

## Primer despliegue

1. Instalar primero `punvent-infrastructure` para provisionar los Compose.
2. Desplegar `punvent-service` para que el servicio interno este sano.
3. Ejecutar despues este flujo; desplegara API Gateway y NGINX/WAF.
4. Las ejecuciones posteriores de las aplicaciones son independientes.
