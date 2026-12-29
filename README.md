# RepairMatch Backend

**Curso:** CS 2031 Desarrollo Basado en Plataforma (DBP, 2026-II)

**Integrantes:**

- Ariana Belen Blanco Anicama
- Camila Araceli Alfaro Chuquino
- Jairo Andre Cunya Villalta
- Royer Sebastian Ramos Vargas
- Adrian Luis Pacheco Sulluchuco

RepairMatch conecta a personas que necesitan reparar un electrodoméstico con técnicos adecuados: el cliente publica una solicitud, recibe propuestas, selecciona un técnico, completa el servicio y deja una reseña.

Para la exposición académica, consulta el [informe de presentación](docs/PRESENTATION_REPORT.md). El README sigue siendo la guía compartida del proyecto.

La [guía de despliegue académico](docs/AWS_DEPLOY.md) documenta la imagen, el perfil `prod`, las variables requeridas y las limitaciones de una base sin migraciones versionadas.

**Recorrido del MVP:** consulta [LOCAL_BACKEND.md](docs/LOCAL_BACKEND.md) para iniciar la API, ejecutar el escenario HTTP/Postman y revisar políticas, permisos y límites. No se incluyen migraciones versionadas de producción.

Para ejecutar la API y una base PostgreSQL aislada con Docker, consulta [la guía de ejecución local](docs/LOCAL_RUNTIME.md).


## Participación del equipo

La rúbrica del Proyecto 2 pide esta tabla. El docente multiplica la nota grupal por el porcentaje de cada integrante: 100 % significa que cumplió por completo sus responsabilidades. **Porcentajes acordados por el equipo.**

| Integrante | Usuario de GitHub | Principales aportes (según el historial de PRs) | Participación |
| --- | --- | --- | --- |
| Royer Sebastian Ramos Vargas | Sebas-Leo | Backend: flujo de colaboración y contrato de errores, propuestas y comparación, paginación, IA local, rankings, verificación de identidad con Didit, ubicación aproximada de la demanda y endurecimiento de seguridad; web: base, sistema de diseño, dashboards, landing, modo oscuro, diseño responsive y despliegue (Vercel, Render, Neon y Cloudinary); móvil: app con Expo Router, identidad visual, mapa con OpenStreetMap y build del APK | 100 % |
| Adrian Luis Pacheco Sulluchuco | AdrianPacheco12343 | Backend: entidades, datos iniciales y endpoints de servicios; móvil: prototipo de login, registro, lista y detalle de solicitudes (PR #25); pruebas y testeo de la app | 100 % |
| Jairo Andre Cunya Villalta | andrehcv | Backend: perfil del técnico, área de cobertura y motor de compatibilidad; web: perfil del técnico, zona de cobertura, geocodificación real de direcciones y pin en el mapa (PR #13 y #23) | 100 % |
| Ariana Belen Blanco Anicama | becomon | Backend: base Spring Boot, identidad (registro, JWT, refresh, CORS), permisos y Postman; web: subida de fotos desde archivos, evidencias en solicitudes, resumen del inicio y pruebas (PR #20 y #21); móvil: módulo de cámara y galería, subida sin firma a Cloudinary, evidencias, indicador de carga y mensajes de error de red, y pruebas (PR #1 y #12) | 100 % |
| Camila Araceli Alfaro Chuquino | camilaalfaro-afk | Backend: solicitudes, evidencias, ciclo de la solicitud y contenedor Docker; web: ciclo de vida de los servicios y reseñas (PR #12, #15 y #16) | 100 % |

## Flujo de trabajo y seguimiento del avance

Consulta la [guía de trabajo del equipo](docs/TEAM_WORKFLOW.md) y el [tablero compartido de avance](https://github.com/Sebas-Leo/repairmatch-backend/issues/1). Las tareas, sus aprobaciones, las solicitudes de integración (pull requests o PR) revisadas y las evidencias de verificación permiten identificar las contribuciones. GitHub Actions comprueba los datos de los PR y actualiza el tablero; ejecuta la verificación Maven del backend; la ejecución de Postman se describe en la guía de registro. Los estados y las listas de verificación son declarados por el equipo; los PR y las integraciones registradas son evidencias observables, no calificaciones ni pruebas de que una funcionalidad esté terminada.

## Qué hace

API REST que cubre el recorrido completo, desde la solicitud hasta la reseña:

`Cliente -> Solicitud de reparación -> Técnicos compatibles -> Propuestas -> Selección -> Servicio -> Reseña`

| Módulo | Funciones implementadas |
| --- | --- |
| Identidad | Registro, inicio y cierre de sesión con JWT, tokens de refresco de un solo uso y permisos por rol |
| Solicitudes | Publicación, búsqueda, paginación, ubicación, cancelación y evidencias con fotos |
| Técnicos | Perfil, zona de servicio y oportunidades compatibles por tipo de equipo y distancia |
| Propuestas | Envío, comparación, ranking con razones y aceptación en una sola transacción |
| Servicios y reseñas | Ciclo del servicio, una reseña por servicio y reputación derivada de las reseñas |
| IA local | Clasificador de texto propio que estructura la descripción de la falla y ayuda a buscar, sin servicios externos |
| Verificación de identidad | Integración opcional con Didit |

El detalle de rutas, permisos y errores está en [API_CONTRACT.md](docs/API_CONTRACT.md).

La web que consume esta API está en [repairmatch-frontend.vercel.app](https://repairmatch-frontend.vercel.app) ([código](https://github.com/Sebas-Leo/repairmatch-frontend)).

## Tecnologías

| Tecnología | Uso |
| --- | --- |
| Java 17 y Spring Boot | Aplicación y API REST |
| Spring Data JPA y PostgreSQL | Persistencia y restricciones relacionales |
| Spring Security | Autenticación con JWT y autorización por rol y propiedad |
| Maven, JUnit y H2 | Compilación y pruebas automatizadas |
| Postman | Colección del recorrido completo en `postman/` |
| OpenAPI | Documentación de la API en desarrollo |
| Docker | Ejecución local de la API y su base de datos |

## Arquitectura

Es un **monolito modular**: una aplicación Spring Boot y una base PostgreSQL, organizadas por módulos de negocio. Así, aceptar una propuesta se resuelve en una sola transacción de base de datos.

## Reglas del dominio

- Una solicitud pertenece al cliente que la publica y a un tipo de electrodoméstico.
- Un técnico es compatible si atiende ese tipo de equipo y la solicitud está dentro de su radio de servicio. La disponibilidad se indica en la propuesta.
- Cada técnico puede enviar una sola propuesta por solicitud.
- Aceptar una propuesta rechaza las demás, cierra la solicitud y crea el servicio en la misma transacción. Un bloqueo sobre la solicitud y restricciones únicas evitan que dos aceptaciones simultáneas creen dos servicios.
- Solo el cliente del servicio puede escribir la reseña, una vez y después de que se complete.
- La reputación del técnico se calcula a partir de sus reseñas y no se puede editar.
- La ubicación exacta del cliente solo se muestra al técnico cuya propuesta fue aceptada.

| Entidad | Estados |
| --- | --- |
| Solicitud | `PUBLICADA`, `CON_PROPUESTAS`, `CERRADA`, `CANCELADA`, `EXPIRADA` (reservado, aún sin uso) |
| Servicio | `PROGRAMADO`, `EN_ATENCION`, `COMPLETADO`, `CANCELADO` |

## Límites actuales

- No incluye pagos ni notificaciones.
- El esquema se actualiza con `ddl-auto=update`; no hay migraciones versionadas.
- Las evidencias se guardan como enlaces a Cloudinary; la API no almacena los archivos.

## Verificación de identidad (Didit)

Capa de confianza opcional ("es una persona real"): cualquier usuario puede verificarse y nunca bloquea el uso de la app. Solo se guardan el estado, la fecha y el id de sesión de Didit; no se guardan imágenes, números de documento ni datos biométricos. Contrato en [`docs/API_CONTRACT.md`](docs/API_CONTRACT.md#identity-verification-didit).

| Variable | Qué es | Dónde se obtiene en la consola de Didit |
|---|---|---|
| `DIDIT_API_KEY` | Clave de la API (cabecera `x-api-key`) | Business Console (API & Webhooks); la clave necesita el privilegio `read:sessions` |
| `DIDIT_WORKFLOW_ID` | UUID del workflow KYC que se usará | Business Console, Workflows: id (UUID) del workflow KYC publicado |
| `DIDIT_WEBHOOK_SECRET` | `secret_shared_key` del destino del webhook | API & Webhooks, Add destination (se muestra al crearlo) |
| `DIDIT_CALLBACK_URL` | A dónde vuelve el usuario al terminar, p. ej. `https://repairmatch-frontend.vercel.app/verification/return` | Lo defines tú |
| `DIDIT_BASE_URL` | Opcional, por defecto `https://verification.didit.me` | |

Webhook: en Didit, agrega un destino con la URL `https://repairmatch-backend.onrender.com/api/verification/identity/webhook` (HTTPS obligatorio), versión `v3`, suscrito al evento `status.updated`. Si falta alguna variable, el endpoint de sesión responde 503 y el resto de la app sigue funcionando. Las columnas nuevas de `users` (`identity_status`, `identity_verified_at`, `identity_session_id`) son nulas por defecto, así que `ddl-auto=update` las agrega sin tocar las filas existentes.
