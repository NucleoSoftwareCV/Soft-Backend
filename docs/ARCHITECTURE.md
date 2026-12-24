# Arquitectura del backend de Oona

Este documento describe la arquitectura que existe actualmente en el repositorio. También establece convenciones para desarrollar nuevas funcionalidades sin presentar como implementado aquello que todavía solo está modelado.

## 1. Visión general

Oona Backend es un monolito modular desarrollado con Spring Boot. El código se organiza mediante **package-by-feature**: cada paquete representa un dominio y, cuando la funcionalidad está implementada, contiene sus propias capas técnicas.

Esto se verificó mediante un análisis de código y ahora se considera un **monolito con arquitectura modular**.

El paquete raíz es:

```text
com.hean.consigueventas.oonabe
```

La aplicación no está dividida en microservicios ni aplica aislamiento estricto entre módulos. Todos los dominios se ejecutan dentro del mismo proceso y comparten la misma base de datos PostgreSQL y el mismo contexto de Spring.

## 2. Estado real de los módulos

La mayoría de los módulos expone casos de uso completos. `audit` y `content` contienen únicamente el modelo JPA.

| Módulo | Responsabilidad | Estado actual |
| --- | --- | --- |
| `appointment` | Citas de sesiones 1:1 entre clientes y profesionales. | API y servicio. |
| `audit` | Registro de acciones administrativas mediante `AuditLog`. | Solo entidad; ningún otro módulo la usa. |
| `auth` | Registro, inicio de sesión con contraseña y con Google, acceso de administradores, recuperación de contraseña, JWT, refresh tokens y límite de intentos. | API, servicios y filtros de seguridad. |
| `booking` | Reservas de eventos: gestión del profesional y del administrador, cancelaciones, historial de estados y liberación programada de plazas vencidas. | API, servicios y tarea programada. |
| `campaign` | Campañas promocionales, participaciones y sorteos. | API pública y de administración. |
| `category` | Categorías de eventos. | API; lectura pública y escritura de administrador. |
| `common` | Seguridad, OpenAPI, correo, datos iniciales, excepciones, enumeraciones y auditoría base. | Infraestructura compartida. |
| `community` | Solicitudes para conectar con otras personas (`MatchRequest`). | API y servicio. |
| `contact` | Envío del formulario de contacto por correo. | API pública. |
| `content` | Secciones configurables de la portada (`HomeSection`). | Solo entidad; la portada se sirve desde `home`. |
| `event` | Eventos, fechas, imágenes, mapa e itinerario. | API pública y de gestión. |
| `experienceType` | Tipos de experiencia. | API; lectura pública. |
| `home` | Secciones de eventos de la portada. | API pública. |
| `interaction` | Eventos favoritos y seguimiento de profesionales. | API y servicio. |
| `masterdata` | Ciudades, interés por ciudades, ubicaciones, técnicas y temas de trabajo. | API y servicios. |
| `notification` | Notificaciones del usuario. | API y servicio. |
| `oneToOneSession` | Servicios 1:1 que ofrecen los profesionales, su disponibilidad y sus bloqueos de agenda. | API pública y de gestión. |
| `payment` | Órdenes, pagos, comprobantes y reservas del cliente. | API y servicio. **El cobro es simulado**: no hay una pasarela de pagos conectada. |
| `professionalApplication` | Solicitudes para convertirse en profesional. | API y servicio. |
| `profileCliente` | Perfil y preferencias del cliente. | API y servicio. |
| `profileProfesional` | Perfil del profesional y directorio público. | API y servicios. |
| `recommendation` | Recomendaciones de eventos. | API y servicios. |
| `review` | Reseñas de eventos y comentarios en perfiles profesionales. | API y servicios. |
| `rewards` | Puntos por asistencia. | API de consulta y servicio. |
| `support` | Tickets de soporte, adjuntos y solicitudes de reembolso. | API y servicios. Aprobar un reembolso no devuelve dinero: `RefundGateway` no tiene implementación. |
| `travel` | Ubicación de referencia del cliente y traslado a los eventos. | API y servicio. |
| `user` | Usuarios, roles y consulta del usuario autenticado. | API y servicio; da soporte a `auth`. |

## 3. Organización interna

Los módulos con casos de uso implementados siguen, en general, esta estructura:

```text
mi_modulo/
├── controller/   # Endpoints HTTP; recibe y devuelve DTOs.
├── service/      # Interfaces de los casos de uso.
│   └── impl/     # Implementaciones, reglas de negocio y transacciones.
├── repository/   # Acceso a datos mediante Spring Data JPA.
├── entity/       # Entidades y relaciones de persistencia.
├── dto/
│   ├── request/  # Contratos de entrada con sufijo Request.
│   └── response/ # Contratos de salida con sufijo Response.
├── mapper/       # Conversión entre entidades y DTOs con MapStruct.
└── security/     # Solo cuando el dominio necesita componentes de seguridad.
```

Esta estructura es una convención, no una descripción de todos los paquetes existentes. Algunos módulos pequeños, como `appointment`, `contact` y `travel`, reúnen sus clases en un solo paquete.

## 4. Flujo de una petición

El flujo habitual de una funcionalidad completa es:

```text
Cliente HTTP
    ↓
SecurityFilterChain / filtros JWT
    ↓
Controller
    ↓
Service (@Transactional)
    ↓
Repository (Spring Data JPA)
    ↓
PostgreSQL
```

Los controladores trabajan con DTOs e inyectan interfaces de servicio. Cada interfaz tiene una única implementación Spring en `service.impl`; las implementaciones delimitan las transacciones y utilizan repositorios para acceder a persistencia. MapStruct realiza la mayor parte de las conversiones entre entidades y DTOs.

Las excepciones de negocio y de recursos inexistentes se transforman en respuestas HTTP mediante `GlobalExceptionHandler`.

## 5. Dependencias entre módulos

### Situación actual

El código todavía permite dependencias directas entre dominios:

- `auth` usa componentes de `user`, incluidos `UserService`, `UserMapper` y `UserRepository`.
- `RefreshTokenService`, dentro de `auth`, usa `UserRepository`.
- `EventOccurrenceService`, dentro de `event`, usa `LocationRepository` y la entidad `Location`.
- Las entidades JPA mantienen relaciones con entidades pertenecientes a otros módulos.

Por lo tanto, no es correcto afirmar que cada servicio solo utiliza repositorios de su propio módulo. Esa regla no se cumple en el proyecto actual.

### Convención para código nuevo

- Un controlador debe delegar en un servicio de su propio módulo y no acceder directamente a repositorios.
- La lógica de negocio debe permanecer en servicios, no en controladores ni mappers.
- Debe evitarse introducir nuevas dependencias circulares entre servicios.
- Para nuevas integraciones entre módulos, se prefiere depender de un servicio o interfaz pública del módulo propietario. El acceso directo a un repositorio de otro módulo debe justificarse y mantenerse dentro de una transacción bien definida.
- Las entidades JPA no deben exponerse directamente en respuestas HTTP; la API debe usar DTOs.

Estas convenciones orientan la evolución del proyecto. No deben interpretarse como garantías de aislamiento que el código ya cumpla por completo.

## 6. Persistencia

- La base de datos principal es **PostgreSQL**.
- Las tablas, columnas, restricciones, índices y secuencias usan nombres ingleses en `snake_case`.
- El acceso a datos utiliza **Spring Data JPA / Hibernate**.
- `spring.jpa.open-in-view=false`, por lo que las relaciones necesarias deben resolverse dentro de la capa de servicio y de su transacción.
- Hibernate crea y actualiza el esquema a partir de las entidades. El perfil `dev` usa `SPRING_JPA_DDL_AUTO` (`update` si no se define); los archivos de Docker Compose le pasan `validate` por defecto. El perfil `prod` tiene `update` fijo e ignora esa variable.
- **El proyecto no usa Flyway ni otra herramienta de migraciones**: no hay dependencia en `pom.xml` ni scripts SQL versionados.
- `update` agrega tablas y columnas, pero no elimina ni renombra las existentes ni amplía las restricciones `CHECK` de los enums. Esos cambios se hacen con clases `ApplicationRunner` que se ejecutan en cada arranque, por lo que deben poder repetirse sin efectos adicionales. Ejemplos: `EventBookingStatusSchemaMigration`, `BookingStatusSchemaMigration` y `NotificationSchemaMigration`.
- `AuditableEntity` centraliza campos de auditoría comunes para las entidades que heredan de ella.
- `SensitiveStringCryptoConverter` cifra campos sensibles que utilizan ese convertidor mediante la clave externa `APP_FIELD_ENCRYPTION_KEY`.

## 7. Seguridad y autenticación

- Spring Security funciona sin sesión (`SessionCreationPolicy.STATELESS`).
- Los access tokens son JWT firmados mediante `jjwt`.
- Las contraseñas se almacenan con BCrypt y factor de coste 12.
- Los refresh tokens se guardan como hash SHA-256, no en texto plano.
- Se admite autenticación con credenciales locales y validación de ID tokens de Google.
- `AuthTokenFilter` procesa el JWT antes de `UsernamePasswordAuthenticationFilter`.
- `AuthRateLimitFilter` aplica una limitación en memoria a las rutas de autenticación. Al ser local al proceso, no constituye un límite distribuido entre varias instancias.
- La autorización combina reglas HTTP en `SecurityConfig` y reglas por método con `@PreAuthorize`.
- Son públicos los endpoints de autenticación, salud, OpenAPI y las consultas públicas configuradas en `SecurityConfig` (por ejemplo, eventos, categorías, ciudades, directorio profesional, reseñas y campañas), además del formulario de contacto y el interés por ciudades. El resto requiere autenticación salvo que se agregue una regla explícita.
- Los secretos y credenciales se obtienen de variables de entorno; no deben almacenarse en el repositorio.

## 8. API y contratos

- La API utiliza el prefijo `/api/v1`, salvo `/api/auth`, `/api/users` y `/api/contact`.
- Los payloads de entrada se validan con Jakarta Bean Validation y `@Valid` cuando corresponde.
- Los contratos HTTP deben definirse con DTOs. Los DTOs de entrada y salida pueden ser distintos cuando sus responsabilidades difieran.
- Los mappers actuales usan `@Mapper(componentModel = "spring")` para integrarse con la inyección de dependencias.
- Springdoc genera la especificación OpenAPI en `/v3/api-docs` y Swagger UI está disponible en `/swagger-ui.html` cuando la documentación está habilitada.
- Los nuevos endpoints deben documentar su propósito, parámetros, respuestas exitosas y errores relevantes.

## 9. Tecnologías activas

- Java 21.
- Spring Boot 3.5.14.
- Maven Wrapper.
- Spring Web MVC.
- Spring Data JPA / Hibernate.
- Spring Security.
- PostgreSQL 17 en la configuración Docker actual.
- MapStruct 1.5.5.Final y Lombok.
- JJWT 0.12.6.
- Springdoc OpenAPI 2.8.16.
- Spring Boot Actuator para `health` e `info`.
- JUnit 5, Spring Security Test y H2 para pruebas.
- Docker con compilación multi-stage y Docker Compose para aplicación y base de datos.

## 10. Convenciones para una nueva funcionalidad

1. Ubicar la funcionalidad en el módulo propietario del concepto de negocio.
2. Si cambia el esquema, comprobar que `ddl-auto=update` lo resuelve. Si no, por ejemplo al agregar un valor a un enum, crear un `ApplicationRunner` que pueda repetirse sin efectos adicionales.
3. Agregar o ajustar las entidades y repositorios necesarios.
4. Definir DTOs de entrada y salida con sus validaciones.
5. Crear el mapper cuando exista conversión entre DTOs y entidades.
6. Implementar el caso de uso en un servicio y definir allí sus límites transaccionales.
7. Exponer el caso de uso desde un controlador del mismo módulo.
8. Configurar autorización y documentar el endpoint en OpenAPI.
9. Agregar pruebas unitarias o de integración de acuerdo con el riesgo y las capas modificadas.
10. Actualizar este documento si cambia la responsabilidad o el nivel de implementación de un módulo.

## 11. Límites actuales

La presencia de entidades o tablas no implica que una funcionalidad esté disponible. En particular:

- Los pagos son simulados y los reembolsos aprobados no devuelven dinero.
- `AuditLog` y `HomeSection` están modelados, pero ningún caso de uso los utiliza.
- Sin migraciones versionadas, no queda un historial de los cambios del esquema ni una forma automática de revertirlos.

Este documento debe actualizarse cuando cambien los módulos o el esquema para conservar una descripción verificable del sistema.
