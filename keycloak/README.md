# Keycloak extensions

Keycloak 26.7 extensions and login theme for Cluster. Keycloak issues the tokens, but it does not store users: on every sign-in it asks the backend for the user and for the password check.

- **User storage provider** (Kotlin, provider id `volunteer-be`): looks users up in the backend over HTTP and validates passwords there.
- **Authenticators**: the login form, password reset and two-factor steps used by the `volunteer-fe-flow` browser flow.
- **Login theme** `volunteer`: page frame, CSS, JavaScript, icons and EN/RO/RU messages.
- **Dockerfile**: builds the provider JAR and a ready-to-run Keycloak image with the theme and realm included.

## Structure

```text
keycloak/
├── src/main/kotlin/com/project/volunteer/kc/
│   ├── authenticator/     login, password reset and two-factor authenticators
│   ├── provider/          user storage provider and its factory
│   └── repository/        HTTP client for the backend
├── src/main/resources/
│   ├── META-INF/services/             provider registration
│   └── theme-resources/               page templates (.ftl) and messages_en/ro/ru.properties
├── themes/volunteer/login/            theme.properties, template.ftl, CSS, JS and icons
├── realm/volunteer-realm.json         realm imported by the Docker image
└── Dockerfile
```

Page templates are packaged in the JAR; the page frame (`template.ftl`) and static files live in the theme folder.

## Running

The simplest way is the full stack from the repository root:

```sh
docker compose up --build --wait
```

Keycloak is then on http://localhost:8080, with the realm imported from `local/volunteer-realm.json` and the demo accounts listed in the [main README](../README.md). After editing that file, run `docker compose up -d --force-recreate --wait keycloak frontend`.

To build only the provider JAR (JDK 21):

```sh
./gradlew shadowJar        # build/libs/volunteer-user-provider.jar
```

## Configuration

The provider reads the backend connection from environment variables:

| Variable | Purpose |
|---|---|
| `KC_BACKEND_URL` | Backend base URL, without a trailing slash (`http://backend:8081` in Compose) |
| `KC_BACKEND_USER` | Service account the provider uses for Basic auth (`keycloak`) |
| `KC_BACKEND_PASSWORD` | Password of that service account. Set it through the environment; never commit it |
| `KC_SPI_USER_STORAGE_PROVIDER_TIMEOUT` | Optional. Milliseconds Keycloak waits for the provider; raise it when the backend can be slow to wake up |

If `KC_BACKEND_URL` is missing, sign-in fails with `KC_BACKEND_URL is not set` in the Keycloak log.

## Troubleshooting

| Symptom | Cause |
|---|---|
| `KC_BACKEND_URL is not set` | The environment variables are not set for Keycloak |
| `timeout`, then `user_not_found` | The backend did not answer in time. Check that it is running and healthy |
| `unexpected status 401` | Wrong `KC_BACKEND_USER` or `KC_BACKEND_PASSWORD` |
| `invalid_user_credentials` | The user exists, but the backend rejected the password |
| Changes to the realm do not appear | Settings were changed in the `master` realm instead of `volunteer`, or Keycloak was not recreated |
| The login page looks unstyled after a change | Browser cache. Reload with Ctrl+Shift+R, or bump the `?v=` version of the CSS and JS files in the theme |
