# Keycloak migration report — Volunteer Shift Planner

**Project:** `xmasfafaton2026` / `volunteer`  
**Reviewed:** 19 December 2026, Git revision `1c439db` on `main`  
**Scope:** Reuse the inherited Volunteer authentication system for our new event and volunteer shift-planning project. The final public domains, product name and hosting platform have yet to be specified.

## 1. Executive summary

Keycloak already works in the new monorepo when it runs through the local Docker Compose stack. The current implementation uses Keycloak 26.7.3, a Kotlin user-storage provider, four custom authentication executions, and an Angular OIDC client. MongoDB and Spring Boot own user accounts and passwords. Keycloak issues the tokens.

On 19 December 2026, the five local services were healthy and `python3 local/smoke.py` passed for NGO, moderator, volunteer and administrator. This verifies the existing authorization-code flow with PKCE, the backend's acceptance of access tokens and the matching MongoDB user and role. The test was run against the existing running containers. It did not rebuild the images or exercise forced password changes, two-factor authentication, account suspension, shift permissions, or hosted infrastructure.

| Priority | Required work | Status |
|---|---|---|
| P0 — retain working login | Keep the current local realm, provider registration, issuer, frontend client and claims aligned. | Working in Compose |
| P0 — new product hosting | Replace inherited hosted endpoints, use a separate identity deployment and database, configure HTTPS, redirects, mail and service credentials. | Required before hosted release |
| P0 — shift-planning permissions | Add event-scoped organizer, coordinator and volunteer authorization, separate imported participants from login accounts, restrict private information. | New feature work |
| P0 — authentication security | Restrict the Keycloak-to-backend service routes, prevent self-assignment of privileged roles, and make OTP validation and activation fail securely. | Code changes required before public exposure |
| P1 — identity lifecycle | Correct locale mapping, account recovery, session revocation, missing claims, and token audience configuration. | Code/configuration changes |
| P1 — branding | Replace inherited login logo, language strings, legal URLs and contact information. | Required if product identity changes |
| Optional | Rename realm, client, provider IDs, theme directory or Kotlin packages. | Coordinated migration only if chosen |

**Recommended technical direction:** Reuse the existing Keycloak provider and application account model for the hackathon. Keep `volunteer`, `volunteer-fe` and `volunteer-be` as internal identifiers. Introduce coordinator permissions in the application's event domain. Deploy an independent Keycloak instance for the new project when a public environment is needed, using its own realm, database, backend and secrets.

This avoids changing every identity contract merely to change the product's display name and lets the team focus on the CSV, assignment and attendance requirements in [README.md](README.md).

## 2. Current authentication architecture

```mermaid
sequenceDiagram
    participant A as Angular SPA
    participant K as Keycloak
    participant P as Kotlin User Storage SPI
    participant B as Spring Boot
    participant M as MongoDB
    A->>K: OIDC authorization request with PKCE S256
    K->>P: Find account by email
    P->>B: GET /api/v1/users?email=... (Basic auth)
    B->>M: Read account
    M-->>B: User data
    B-->>P: User data
    K->>P: Validate password
    P->>B: POST /api/v1/users/login (Basic auth)
    B->>M: Read BCrypt password hash
    B-->>P: Credential result
    K->>B: Password change or OTP when required via provider
    K-->>A: Authorization code
    A->>K: Exchange code with PKCE verifier
    K-->>A: Access / ID / refresh tokens
    A->>B: GraphQL with bearer access token
    B->>K: Fetch public signing keys when needed
    B->>M: Get current user using external_id
    B-->>A: Current user, role and authorized data
```

### Responsibilities

| Component | Relevant implementation |
|---|---|
| User persistence and password hashing | [User entity](backend/src/main/kotlin/com/project/volunteer/users/Entity.kt), [UserServiceImpl](backend/src/main/kotlin/com/project/volunteer/users/service/UserServiceImpl.kt), MongoDB `users` |
| Federated account lookup, password validation | [VolunteerUserStorageProvider](keycloak/src/main/kotlin/com/project/volunteer/kc/provider/VolunteerUserStorageProvider.kt) |
| Keycloak representation of an application user | [VolunteerUserAdapter and VolunteerUser](keycloak/src/main/kotlin/com/project/volunteer/kc/Models.kt) |
| Internal HTTP connection and JSON contract | [BackendRepository](keycloak/src/main/kotlin/com/project/volunteer/kc/repository/BackendRepository.kt) |
| Login, password recovery, password update, OTP | [Custom authenticators](keycloak/src/main/kotlin/com/project/volunteer/kc/authenticator/) and [realm configuration](local/volunteer-realm.json) |
| JWT signature validation and authority mapping | [SecurityConfig](backend/src/main/kotlin/com/project/volunteer/config/SecurityConfig.kt), [CustomJwtConverter](backend/src/main/kotlin/com/project/volunteer/config/jwt/CustomJwtConverter.kt) |
| OIDC browser lifecycle, token refresh, logout | [AuthService](frontend/src/app/service/auth.service.ts) |
| Current user and frontend role checks | [CurrentUserLoaderService](frontend/src/app/service/current-user-loader.service.ts), [UserSessionService](frontend/src/app/service/user-session.service.ts), [roles.config.ts](frontend/src/app/config/roles.config.ts) |

Angular calls `getCurrentUser` after authentication. Spring derives the user's identity from `external_id`, fetches their application record and returns the profile used by the frontend. Existing user passwords are verified by Spring using BCrypt. Keycloak keeps the realm configuration, keys, clients and sessions in its own database.

## 3. What is already migrated

The previous package namespace `com.portocale.volunteer` has already been moved to `com.project.volunteer`. Within Keycloak the new namespace is `com.project.volunteer.kc`.

- [keycloak/build.gradle.kts](keycloak/build.gradle.kts) uses Kotlin 2.2.21, JDK 21, Keycloak SPI dependencies at 26.7.3 and Shadow for the provider JAR.
- Both [META-INF/services descriptors](keycloak/src/main/resources/META-INF/services/) reference the new fully qualified Kotlin class names.
- [keycloak/Dockerfile](keycloak/Dockerfile) builds `volunteer-user-provider.jar`, installs the theme and provider, and builds the Keycloak image at the matching runtime version.
- [compose.yaml](compose.yaml) supplies Keycloak with a backend URL and the same service password that Spring reads. It imports [local/volunteer-realm.json](local/volunteer-realm.json).
- The Angular local build uses the new Compose backend via Nginx. The local Spring profile accepts tokens from the local issuer and reads signing keys over the Docker network.
- The realm disables `VERIFY_PROFILE`, avoiding a Keycloak profile-write attempt on the read-only external user adapter.

A further package rename is unnecessary for the shift-planning work. If the team later chooses one, update package declarations, imports, Gradle group, service descriptor class names and build paths together. The provider's Java class name and its configured provider ID are distinct.

## 4. Environment and endpoint migration

The current local environment should be the baseline. The inherited hosted configuration is still present elsewhere in the checkout.

| Configuration | Local now | Example new hosted environment |
|---|---|---|
| Browser application | `http://localhost:4200` / dev server `http://localhost:4201` | `https://app.example.org` |
| Keycloak public base URL | `http://localhost:8080` | `https://auth.example.org` |
| Realm | `volunteer` | `volunteer` |
| Frontend OIDC client | `volunteer-fe` | `volunteer-fe` |
| Token issuer (`iss`) | `http://localhost:8080/realms/volunteer` | `https://auth.example.org/realms/volunteer` |
| Keycloak-to-Spring URL | `http://backend:8081` | Private address of the new backend, e.g. `https://backend.internal` |
| Spring JWKS URL | `http://keycloak:8080/realms/volunteer/protocol/openid-connect/certs` | A reachable JWKS URL for the new Keycloak instance |
| Browser API paths | `/api`, `/graphql`, `/graphql/public` | Same paths through new application proxy, or approved new backend URL |
| Spring user database | `mongodb://mongo:27017/volunteer_local` | Independent new MongoDB database |
| Keycloak database | `dev-file`, disposable local container | Persistent PostgreSQL for production |
| Email | Mailpit | Configured new project's SMTP service |

The hosted domains above are placeholders. Replace them with the team's actual addresses before deployment.

### 4.1 Backend and frontend configuration files

| File | Change required |
|---|---|
| [frontend/src/environments/environment.ts](frontend/src/environments/environment.ts) | Keep local endpoints. |
| [frontend/src/environments/environment.prod.ts](frontend/src/environments/environment.prod.ts) and [environment.test.ts](frontend/src/environments/environment.test.ts) | Replace the old Render API `volunteer-be-rs60.onrender.com` and DuckDNS identity server `volunteer-kc.duckdns.org` with new environment-specific addresses. Keep the realm/client consistent. |
| [frontend/angular.json](frontend/angular.json), [frontend/Dockerfile](frontend/Dockerfile) | Docker currently compiles using `--configuration local`. Create or select an appropriate hosted build configuration to use the new production values. Angular environment files are baked into the frontend build. Confirm whether we deploy the static Nginx build or the existing SSR production build. |
| [backend/src/main/resources/application.yml](backend/src/main/resources/application.yml) | Replace the inherited hosted issuer. Externalize environment-dependent Keycloak, database and mail settings into explicit deployment configuration. |
| [backend/src/main/resources/application-local.yml](backend/src/main/resources/application-local.yml) | Preserve the external issuer and internal JWKS split and the local-only data profile. |
| [compose.yaml](compose.yaml) | Keep local settings. Define a hosted deployment configuration with real hostname, persistent database, mail, secrets, and HTTPS routing. |
| [frontend/nginx.conf](frontend/nginx.conf) | Keep the same-origin API routing if using Nginx with a private Spring service. Check that deployed API paths and authorization forwarding agree. |
| [frontend/wrangler.toml](frontend/wrangler.toml) | Change the hosted deployment target and build settings if deploying the frontend through Cloudflare Workers. |
| [keycloak/README.md](keycloak/README.md) | Replace inherited VM, old-host configuration and manually created production flow instructions with our own deployment runbook. |

Example Spring deployment configuration when API audience validation is added in section 6:

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: ${OIDC_ISSUER_URI}
          jwk-set-uri: ${OIDC_JWKS_URI}
          audiences:
            - ${OIDC_API_AUDIENCE}
```

Keep the issuer equal to the address emitted by Keycloak, including scheme, port and realm path. Spring can use a separate internal JWKS address while validating the browser-visible issuer. [Spring Security JWT resource server reference](https://docs.spring.io/spring-security/reference/7.0/servlet/oauth2/resource-server/jwt.html)

### 4.2 Keycloak runtime variables

| Variable | Purpose |
|---|---|
| `KC_BACKEND_URL` | Base URL for the custom provider's REST calls. Use the new Spring backend and its private network address. |
| `KC_BACKEND_USER` | Dedicated service username. Must match the account configured in Spring. |
| `KC_BACKEND_PASSWORD` | The secret that Spring accepts for that account. |
| `KC_SERVICE_PASSWORD` (Spring) | Corresponds to `KC_BACKEND_PASSWORD`. Compose currently gets both from `VOLUNTEER_SERVICE_PASSWORD`. |
| `KC_HOSTNAME` | Canonical browser-visible Keycloak URL. |
| `KC_DB`, `KC_DB_URL`, `KC_DB_USERNAME`, `KC_DB_PASSWORD` | Persistent PostgreSQL connection in hosted deployment. |
| `KC_HTTP_ENABLED`, `KC_PROXY_HEADERS` | Configure according to the TLS termination and trusted proxy. For example, with TLS termination at a proxy that overwrites X-Forwarded headers, use HTTP on the private network and `xforwarded`. |
| `KC_BOOTSTRAP_ADMIN_USERNAME`, `KC_BOOTSTRAP_ADMIN_PASSWORD` | Bootstrap administration of a fresh instance, with secure values supplied during provisioning. |
| `KC_HEALTH_ENABLED` | Enable health endpoints for deployment checks. |

`BackendRepository.getInstance()` creates a process-wide singleton using environment variables. A Keycloak instance running two realms with this provider would point both at the same Spring backend. Deploy the new project's own instance, or refactor the factory and repository to resolve URL and credentials per federation component if a shared identity server is explicitly required.

Use `start --optimized` with the production image and PostgreSQL configuration, HTTPS at the public edge and trusted network boundaries. The existing local `start-dev`/`dev-file` setup and development password are intended for local rehearsal. [Keycloak hostname](https://www.keycloak.org/server/hostname), [production configuration](https://www.keycloak.org/server/configuration-production)

## 5. Realm, authentication flow and client

Use [local/volunteer-realm.json](local/volunteer-realm.json) as the versioned starting point for a new realm. It contains the settings the current code actually expects.

### Realm settings

- Realm `volunteer`, enabled, login with email, password recovery enabled.
- Theme `volunteer`; supported languages `en`, `ro`, `ru`.
- Federation provider `volunteer-be`, enabled, `NO_CACHE` so federation uses backend account information without a long-lived Keycloak user cache.
- Native Keycloak self-registration should stay disabled. The existing application performs registration and OTP confirmation through the public GraphQL API.
- Keep `VERIFY_PROFILE` disabled while the external user adapter stays read-only. Review other required actions for compatibility.
- Local realm currently uses `sslRequired: none`. Use HTTPS and an appropriate production realm SSL policy in the hosted realm.

### Browser and password recovery flows

```text
local-browser
├── auth-cookie                         ALTERNATIVE
└── local-forms                         ALTERNATIVE (subflow)
    ├── credentials-login-form          REQUIRED
    ├── reset-credentials-form           REQUIRED
    └── two-factory-form                 REQUIRED

local-forgot
└── forgot-password-form                 REQUIRED
```

Bind `local-browser` as the Browser flow and `local-forgot` as the Reset credentials flow. The factory IDs above are defined in the Kotlin authenticator factory files. `two-factory-form` is the exact existing ID despite its spelling. The password-update and OTP executions conditionally continue based on `forceResetPassword` and `twoFactorEnabled`. Keep the built-in administrator login on the master realm.

The old standalone README documents a production browser flow with two custom form executions. The current local JSON includes the third OTP execution. Use the current JSON for migration and validate all branches, including failures.

### Frontend client settings

| Setting | Required value |
|---|---|
| Client ID | `volunteer-fe` (or coordinated new ID) |
| Protocol | OpenID Connect |
| Client authentication | Off (public SPA) |
| Standard flow | Enabled |
| Direct access grants | Disabled |
| PKCE | `S256` |
| Valid redirect URIs | Local `http://localhost:4200/*` and `http://localhost:4201/*`; hosted values restricted to required application routes |
| Web origins | Exact local or hosted frontend origins, including scheme and port |
| Post-logout redirect URIs | Match frontend logout destination, currently `/guest`; include required origins and paths |
| Default client scopes | `profile`, `email`, `basic` (as in current realm) |
| Protocol mappers | Custom `role` and `external_id`, described below |

`AuthService` runs `check-sso`, uses `S256`, refreshes access tokens near expiry and clears application state on logout. Its default login returns to the application root and its logout returns to `/guest`. Test any additional guarded deep links before tightening production redirects. A public SPA uses no client secret. [Keycloak JavaScript adapter](https://www.keycloak.org/securing-apps/javascript-adapter)

### Applying realm changes

Current local Compose mounts the JSON into `/opt/keycloak/data/import`. For the disposable local environment, after editing the realm run the documented command:

```sh
docker compose up -d --force-recreate --wait keycloak frontend
```

This recreates the local Keycloak container and its container-local realm state. Backend MongoDB data remains in its separate named volume. Existing sessions may expire. For a deployment with persistent Keycloak storage, an existing realm is skipped by startup import. Apply changes using the Admin Console or a controlled admin CLI/configuration migration after backing up the realm/database. [Keycloak realm import and export](https://www.keycloak.org/server/importExport)

## 6. User identity and access-token contract

The current provider exposes user attributes from Spring. The protocol mappers and Spring JWT converter together form a contract.

| Claim | Expected contents | Current consumer |
|---|---|---|
| `iss` | Configured realm issuer | Spring JWT decoder |
| `sub` | Keycloak user subject (federated storage identity) | Angular session cache |
| `external_id` | Raw stable Spring/MongoDB user ID (string) | `CustomJwtConverter` -> `Principal.userId` |
| `role` | JSON array such as `["NGO"]` | `CustomJwtConverter` -> `ROLE_NGO` |
| `email` | Registered account email | `Principal.email` |
| `given_name`, `family_name` | User's first and last names | `Principal.firstName`, `Principal.lastName` |
| `aud` | New API audience when configured | Add audience validation on Spring |

The `role` mapper reads the user attribute `role` with `multivalued: true`. The `external_id` mapper reads `externalId` with `multivalued: false`. Both are emitted into access and ID tokens. The current Spring converter reads `role`, not Keycloak's built-in `realm_access.roles` or `resource_access` claims. The current identity in Spring comes from `external_id`, even though the comments in `CustomJwtConverter` and `Principal` refer to `sub`.

Required improvements:

1. Preserve stable application user IDs across deployments. Realm/component changes may change the federated Keycloak `sub`. Invalidate old sessions when switching issuers or federation components. Keep business relationships keyed by the application ID.
2. Correct the JWT converter documentation and handle absent/malformed required claims with a controlled authentication failure instead of unchecked `error(...)` calls.
3. Define an API audience such as `volunteer-api`. Add an access-token audience mapper in Keycloak and configure Spring `spring.security.oauth2.resourceserver.jwt.audiences` to accept that audience. Test a token intended for a different client/resource, wrong issuer, expiry and invalid signature. Roll out the mapper and decoder configuration together. [Spring Security JWT audience validation](https://docs.spring.io/spring-security/reference/7.0/servlet/oauth2/resource-server/jwt.html)
4. Plan session invalidation or a current-account check for suspension, deletion and permission changes. A signed access token can carry old role/status information until expiry. `NO_CACHE` does not make an already-issued token reflect a database update. Enforce event membership from the database on each protected operation.
5. Review the current profile cache in [UserSessionService](frontend/src/app/service/user-session.service.ts) when changing realm or client. The cached `subject` is the token's `sub`. Prefer including the issuer in the cache identity and clearing user data when current-user retrieval fails or identity changes.

## 7. Keycloak-to-backend REST contract

The custom provider obtains data and verifies credentials through [BackendRepository.kt](keycloak/src/main/kotlin/com/project/volunteer/kc/repository/BackendRepository.kt). When we change Spring or introduce a replacement backend, maintain these contracts or coordinate a provider update.

| Method and path | Input | Expected result |
|---|---|---|
| `GET /api/v1/users?email=...` | Email query parameter | HTTP 200 with user JSON, 404 when absent |
| `GET /api/v1/users/{id}` | Raw MongoDB user ID | HTTP 200 with user JSON, 404 when absent |
| `POST /api/v1/users/login` | `email`, `password` | HTTP 200 only for accepted credentials, 4xx for rejection |
| `POST /api/v1/users/password/update` | `userId`, `currentPassword`, `newPassword` | 200 after updating password and clearing reset flag |
| `POST /api/v1/users/password/reset` | `email` | 200 if recovery request accepted |
| `POST /api/v1/two-factor/{userId}` | Empty body | HTTP 200 and successful OTP dispatch |
| `POST /api/v1/two-factor/{userId}/confirm` | `otp` | HTTP 200 and successful OTP verification, otherwise rejection |

A minimal user DTO (illustrative values):

```json
{
  "id": "stable-application-user-id",
  "firstName": "Demo",
  "lastName": "Organizer",
  "email": "organizer@example.test",
  "role": "NGO",
  "status": "ACTIVE",
  "suspendedUntil": null,
  "locale": "en",
  "forceResetPassword": false,
  "twoFactorEnabled": false
}
```

`status` supports `ACTIVE`, `INACTIVE`, and `SUSPENDED`. The adapter rejects inactive accounts and suspended accounts until their suspension expires. The DTO must use the expected field names and enum values. Jackson currently ignores unknown fields.

### 7.1 Mismatch to fix — account language

Spring's [UserApi](backend/src/main/kotlin/com/project/volunteer/users/Model.kt) returns `language` (`EN`, `RO`, `RU`). Keycloak's [VolunteerUser](keycloak/src/main/kotlin/com/project/volunteer/kc/Models.kt) reads `locale` and defaults to `en`. The backend's current JSON will therefore leave the Keycloak locale at its default. Introduce an explicit federation DTO returning a lower-case locale or map `language` to the Keycloak locale in the provider. Test login language for each configured language.

### 7.2 Service separation and least privilege (P0)

Spring's `SecurityConfig` enables both Basic and bearer authentication and gives the local service account the `ADMIN` role. `/api/v1/**` is generally accessible to any authenticated identity unless a stricter method-level rule applies. Existing password reset/update and password-check service methods lack dedicated service-role checks. Existing two-factor REST methods accept a caller-supplied user ID and their service methods permit all four application roles.

The result is that the current service authentication boundary is too broad for a hosted shift planner. Some user and credential-management operations can be reached by application bearer identities.

Change our backend as follows:

- Define a dedicated authority, e.g. `ROLE_KEYCLOAK_SERVICE`, assigned only to the server-side Basic service account. Restrict the federation routes to that authority and enforce it at the backend, including the password-reset/login/OTP routes.
- Prefer a dedicated internal REST controller and narrow DTO. Existing user lookup returns contact information and other profile fields which Keycloak does not need. Exclude password hashes and unrelated profile data from federation responses.
- Maintain public registration and self-service account routes via their separately authorized GraphQL/REST entry points. Update `BackendRepository` URLs if the federation routes move. Keep the service account out of the Angular bundle.
- Split or scope security filter chains so Basic service credentials cannot access unrelated APIs. Restrict `/graphql` to valid application JWTs. Deny public network access to internal routes. Nginx currently strips Basic credentials from browser traffic, but backend authorization must be sufficient on its own.
- Apply rate limits to account lookup, login, reset and OTP dispatch, and bound backend timeouts. The HTTP client currently sets a 60-second timeout per call. Distinguish backend outage/401 from unknown user or invalid password in operational logs without logging credentials.

Before release, also constrain public registration. GraphQL `CreateUserRole` includes `MODERATOR`, and `UserServiceImpl.selfRegister` preserves the supplied role. Change the server-side policy so an untrusted registrant can obtain only approved self-service roles, normally `VOLUNTEER` and possibly `NGO`; moderators and administrators must be explicitly provisioned. Check REST creation and role-change paths separately.

## 8. Password recovery and two-factor authentication

### 8.1 Password recovery

`ForgotPasswordAuthenticator` calls Spring to reset the password. `UserServiceImpl.requestPasswordReset` immediately saves a new temporary BCrypt hash and sends the temporary password by email. `forceResetPassword` forces the custom password-update screen after a successful login with the temporary password.

This flow needs explicit testing after migration, including the new email service, both successful and failed password changes, and existing sessions. For public use, prefer a short-lived, single-use recovery token with rate limits, a neutral acknowledgement for unknown email addresses, and atomic consumption when the new password is chosen. Preserve the old password until recovery is successfully completed. This removes the inherited behavior where initiating recovery changes another user's credentials before they prove mailbox control.

### 8.2 OTP defects to fix (P0)

The local realm already binds `TwoFactoryAuthenticator`, but the smoke test only uses seeded accounts with two-factor disabled. Inspection found several issues in the inherited flow:

| Finding | Source | Change |
|---|---|---|
| OTP verification accepts any HTTP 200. Spring may return HTTP 200 with JSON `false` when the code matches but the stored OTP state is invalid (expired or attempt limit exceeded). | `BackendRepository.validateOtp` / `executeOkCheckingRequest`, `TwoFactorServiceImpl.validateTwoFactory`, `TwoFactorController` | Parse the Boolean response for OTP operations or make failed verification return a consistent non-2xx status. Require explicit success before `context.success()`. |
| OTP dispatch result is ignored. | `TwoFactoryAuthenticator.authenticate` | Show a retryable error if dispatch fails and avoid starting a countdown as though mail was sent. |
| TTL is parsed before its null check, and resend detection uses raw query-string substring. | `TwoFactoryAuthenticator.action` and `.authenticate` | Validate TTL and user before parsing, handle missing/malformed data and read the actual query/form parameter. |
| OTP records are scoped to user ID, and resend deletes/replaces existing codes. | `TwoFactorServiceImpl.dispatchTwoFactorOtp`, `TwoFactor` | Bind login OTP to an authentication challenge/session and purpose, enforce resend cooldown and atomically consume valid codes to prevent concurrent reuse. |
| Enabling `twoFactorEnabled` in `updateUserPreferences` is independent of proof of OTP confirmation. Angular also ignores the Boolean returned by `confirmTwoFactor` before updating preferences. | `UserServiceImpl.update`, `User.toUpdatedUser` in `Extensions.kt`, `TwoFactorGraphQlController`, [profile-settings.ts](frontend/src/app/pages/profile/profile-settings/profile-settings.ts) | Move activation into a backend operation that verifies OTP and changes the account state atomically. Require authenticated ownership and a deliberate verified disable operation. Check false results in Angular. |
| Password-check service compares the BCrypt hash and returns `requires2Fa = false` unconditionally. | `UserServiceImpl.login` | Enforce account status in the credential service and define the response semantics clearly. Keycloak currently uses the separate `twoFactorEnabled` attribute for the OTP execution. |

Keep the OTP facility tied to the identity/account system. Attendance check-in for a shift is a separate business operation, using the authorized coordinator's account and assignment data.

## 9. Authorization for the new shift planner

The inherited role values appear in Spring `UserRole`, REST and GraphQL enums, Angular role configuration and token mapping:

| Global role | Existing purpose |
|---|---|
| `ADMIN` | Backend administration |
| `MODERATOR` | Event moderation |
| `NGO` | Organization creates/manages its events |
| `VOLUNTEER` | Browse events and enroll |

The new project requires organizer, coordinator and volunteer permissions on particular events. Implement these in Spring and the new domain models. In particular, the same person may coordinate one event and participate in another.

### Proposed application model

- Event ownership references a stable application `User.id` (the token's `external_id`). Existing events have `createdBy` and can use that as the initial organizer identity while membership is introduced.
- Add an event membership/permission model containing `eventId`, `userId`, and an event-level permission such as `ORGANIZER`, `COORDINATOR` or `VOLUNTEER` where appropriate. Ensure assignment to a coordinator role requires authorization by that event's organizer or an explicit administration policy.
- Keep CSV-imported people in an event participant collection/model with event-local contact details and availability. A participant may have no account. Link a participant to a login account later through a verified invitation or matching process. Avoid automatically creating credentials for imported addresses or deduplicating global account records on phone alone.
- Each assignment references a shift and participant; authenticated volunteer visibility is tied to the participant's verified account linkage.
- Resolve the acting user from `Principal.userId`. Determine the target event from the loaded assignment/shift/participant record. Never trust a caller-supplied user ID or event ID to prove ownership.

### Permission matrix for the hackathon

| Action | Organizer of event | Assigned coordinator | Volunteer of event | Public |
|---|---|---|---|---|
| Import CSV and access full availability/contact records | Yes | No | No | No |
| Create shifts and run assignment | Yes | No | No | No |
| Edit or override assignment | Yes | No by default | No | No |
| Read roster for assigned shift | Yes | Minimal fields | Own assignment | Published view only |
| Check in or correct attendance | Yes | Assigned scope only | No unless explicitly designed | No |
| Publish schedule | Yes | No | No | No |
| View published schedule and aggregate hours | Yes | Yes | Yes | Yes |
| Access another event's private information | Only with authorized membership | Only with authorized membership | Own permitted data | No |

Existing `@PreAuthorize` service annotations provide global-role gates. Add event/shift-level ownership checks to every new protected resolver and its business service. Use distinct GraphQL response types for full organizer records, minimal coordinator rosters and public schedule snapshots. The schema's current `User` type exposes email and phone, and `UserService.getById` is available to all four roles. Restrict `getUserById` and direct REST user lookup, keep `getCurrentUser` self-scoped, and review the `EventDetails` contact fields exposed by public queries. See [UserService.kt](backend/src/main/kotlin/com/project/volunteer/users/service/UserService.kt), [UserGraphQlController.kt](backend/src/main/kotlin/com/project/volunteer/users/controller/UserGraphQlController.kt), and [types.graphqls](backend/src/main/resources/graphql/types.graphqls).

**Keycloak change for this feature:** None is required if event permissions stay in Spring and existing global roles remain. If a new global `COORDINATOR` role is selected instead, update `UserRole`, REST/GraphQL enums and mappings, `@PreAuthorize` gates, demo seeding, frontend role/route checks and tests. Regenerate GraphQL clients from the backend schema. A global role still needs event-level membership checks.

## 10. Login theme and inherited branding

If the new project changes its visual identity, update the theme as follows.

| File or directory | Change |
|---|---|
| [keycloak/themes/volunteer/login/template.ftl](keycloak/themes/volunteer/login/template.ftl) | Replace `VOLUNTEERIO` header/alt text and inherited page branding. |
| [login/resources/assets](keycloak/themes/volunteer/login/resources/assets/) | Replace inherited logo/favicon. Keep existing control icons if suitable. |
| [login/resources/css/volunteer.css](keycloak/themes/volunteer/login/resources/css/volunteer.css) | Align typography, colors and mobile spacing with new frontend. Account for the external Google Fonts dependency if offline rehearsal matters. |
| [theme-resources/messages](keycloak/src/main/resources/theme-resources/messages/) | Update EN/RO/RU display names, support contact and copyright. The legal links currently point to an inherited Workers deployment. Replace URLs with actual new privacy/terms routes. |
| [theme-resources/templates](keycloak/src/main/resources/theme-resources/templates/) | Review each login, forgotten password, confirmation, forced change and OTP template. Preserve form field names, authentication action URLs and dynamic Keycloak attributes. |
| [keycloak/themes/volunteer/login/theme.properties](keycloak/themes/volunteer/login/theme.properties) | Preserve parent theme and asset references. Version assets where deployment/browser caching requires it. |

The visible project name can change while theme directory `volunteer` remains. Rebuild the provider JAR for changes under `keycloak/src/`, and rebuild/copy the theme for changes under `keycloak/themes/`.

## 11. If realm or client identifiers must change

Only perform the coordinated changes below if we decide to use new internal identifiers.

| Rename | Locations that must change together |
|---|---|
| Realm `volunteer` | Realm JSON `realm`, import filename/mount, Compose discovery healthcheck, local and hosted Spring issuer/JWKS, all Angular environments, `local/smoke.py`, documentation and deployment tooling. |
| SPA client `volunteer-fe` | JSON `clients[].clientId`, all Angular environments, smoke test and hosted Keycloak client configuration. |
| Federation provider `volunteer-be` | `VolunteerUserStorageProviderFactory.PROVIDER_ID`, JSON `components[].providerId` and currently configured federation component. Test federated user ID and session behavior after migration. |
| Flow or execution ID | Realm authentication flow aliases/bindings/execution IDs, matching authenticator factory IDs as appropriate, deployment runbook. |
| Theme `volunteer` | Theme directory, realm `loginTheme`, Docker copy/deployment paths and instructions. |
| Provider JAR `volunteer-user-provider.jar` | Shadow archive name and Dockerfile copy path, plus any manual installation instructions. |

Treat changes to the issuer and federation component as identity migrations. Prefer a new realm or identity environment with explicit cutover and reauthentication. Preserve the backend application's original ID when migrating accounts and business records. Imported shift participants should remain synthetic during the hackathon, and old project accounts/data should be migrated only with explicit team ownership and a data mapping plan.

## 12. New hosted deployment procedure

1. Confirm application name, public URLs, frontend delivery model, new database, email delivery and owner of identity infrastructure.
2. Provision separate MongoDB and Keycloak PostgreSQL storage. Configure environment-specific secrets using deployment facilities. Ensure Spring uses the new database and mail settings and an explicit non-local profile.
3. Build the Spring service and the custom Keycloak image. Use the checked-in local realm as the initial template, add real redirects/origins, audience mapper and production settings, then import to the new Keycloak deployment. Preserve Keycloak signing keys and database across normal restarts.
4. Configure HTTPS routing, issuer and private backend connection. Restrict access to Keycloak management endpoints and Spring's internal REST API. Update the existing security configuration's wildcard CORS for any deployed direct browser-to-Spring access. Keep Swagger/GraphiQL and detailed actuator health private in production.
5. Set the Angular environment to the new `url`, `realm`, `clientId` and API paths. Build the intended hosted frontend configuration. No production Keycloak service password belongs in Angular.
6. Provision authorized synthetic test identities in the new backend, complete registration/role setup and run identity tests. Deploy event roles, participant linkage, privacy and OTP fixes before public use.
7. Verify backup/restore for both databases and run smoke/negative tests against the new environment. Retain the last working image and realm configuration for rollback.

The inherited standalone Keycloak README describes an older Oracle VM/Render/Workers topology. Its live configuration was outside this review. Treat those hostnames as historical configuration until the new infrastructure is confirmed. A new deployment should have its own runbook, environment-specific realm provisioning and CI build/smoke checks.

## 13. Verification plan

### Local baseline — verified 19 December 2026

Commands executed against the existing local stack:

```sh
docker compose ps
python3 local/smoke.py
```

Output from the smoke test:

```text
Angular, Mailpit, public query and private access check passed
ngo login and current user passed
moderator login and current user passed
volunteer login and current user passed
admin login and current user passed
```

### Build and smoke checks after implementation

```sh
docker compose up --build --wait
python3 local/smoke.py
curl -fsS http://localhost:8080/realms/volunteer/.well-known/openid-configuration
curl -fsS http://localhost:8080/realms/volunteer/protocol/openid-connect/certs
```

Use `http://localhost:4200` for manual UI tests. For frontend live reload the existing `4201` redirect/origin is already configured. If the realm or client ID changes, update both the smoke test and these URLs. Test and lint after edits using the project's documented commands: backend `./gradlew test`, `./gradlew detekt`; Keycloak `./gradlew shadowJar`; frontend `pnpm codegen` after schema changes, `pnpm lint`, and `pnpm test`.

### Acceptance tests to add/run

| Area | Test | Expected result |
|---|---|---|
| Startup | Clean Compose startup and existing-data restart | Discovery, JWKS, frontend and all four logins work |
| OIDC | Code + PKCE, refresh, logout, failed credentials, dev origin `4201`, hosted origin and protected deep links | Correct routing, session restoration and logout; invalid login never receives a token |
| JWT | Expired, forged, wrong issuer, wrong audience, missing/malformed application claims | Controlled rejection, no access to protected GraphQL |
| Service authorization | Anonymous and each application role call internal federation routes; service credentials call permitted routes | Internal calls restricted to dedicated service identity; ordinary users retain authorized profile access |
| Registration | Self-register legitimate volunteer/NGO, request MODERATOR/ADMIN | Correct verification and allowed roles only |
| Account state | Unverified, actively suspended, expired suspension, deleted account and existing session after revocation | Documented policy enforced and access revoked as required |
| Recovery | Known/unknown email, repeated request, invalid/expired recovery, valid password change | Neutral response, no premature credential replacement in improved flow, single-use recovery |
| OTP | Disabled, enabled, correct, wrong, expired, exhausted, replayed, HTTP 200 false, resend, backend failure | Token issued only after required verification, safe retry and consistent state |
| Event permissions | Organizer A tries event B, coordinator tries unassigned shift, volunteer requests another participant, anonymous accesses private resolver | Membership and field restrictions reject unauthorized access |
| Public schedule | Publish and query schedule, contact fields, private attendance status | Published safe fields and intended aggregates only |
| Persistence | Recreate hosted service with same database, rotate keys, check issuer/claims | Realm, clients, federation and business identities stay consistent |

### Troubleshooting

| Symptom | What to inspect |
|---|---|
| `invalid_redirect_uri` | Actual callback URI including host, port and path versus Keycloak client settings. |
| Frontend still opens old login or API | Selected Angular build configuration, environment files and deployed bundle. |
| `KC_BACKEND_URL is not set` | Provider environment variables inside Keycloak container. |
| Provider logs HTTP 401 or 403 | Service account/password/authority in Spring and endpoint restrictions. |
| `user_not_found` or login timeout | Backend health, DNS/private route, database, lookup response and provider timeout. |
| Login succeeds but `/graphql` returns 401 | JWT issuer, signing keys, audience, token expiry and Spring logs. |
| Login succeeds but profile load fails | `external_id`, application data, required claims, role mapping and private GraphQL response. |
| Login succeeds but feature access is wrong | Token role, services' role gates, database event membership, current-user response and Angular route configuration. |
| `ReadOnlyException` during login | Required actions that try to persist changes in Keycloak's external adapter, including profile verification. |
| OTP appears but never arrives or accepts rejected state | Spring email/OTP logic, provider response handling and Keycloak authentication session state. |
| Changes to realm ignored | Existing realm skipped during startup import, persistent database or incorrect realm selected. |
| Logo or styling still old | Theme directory selected, installed provider JAR, image rebuild and browser cache. |

## 14. Proposed implementation ownership and completion criteria

| Work package | Expected owner area | Deliverable |
|---|---|---|
| Realm/client/configuration and custom flows | Keycloak/infrastructure | Working versioned realm and independent deployed identity service |
| Federated account API, JWT, OTP and credential security | Backend | Secure service boundary and compatible, tested authentication contract |
| Event membership, privacy and access checks | Backend | Event-scoped permissions and safe GraphQL responses |
| Environment selection and current-user UX | Frontend | New deployment connects to the correct realm/API and shows authorized controls |
| Branded login and password forms | Keycloak/frontend | Updated theme in all supported languages |
| Test/rehearsal | Team | Recorded smoke and negative tests on local and intended hosted environments |

For the hackathon local demo, login is already complete enough to begin implementing shift planning. The remaining feature-critical work is event-scoped authorization, account-to-participant linkage and public/private schedule data. Hosted release additionally requires resolving deployment settings, secrets, account security and the inherited recovery/OTP defects.

Completion means we can boot the new project, register and authenticate supported account types through its own identity stack, get the correct backend identity and role, perform only permitted event/shift operations, and publish a schedule without exposing private participant data. The acceptance matrix above defines the verification still required.
