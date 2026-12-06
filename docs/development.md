# Development and deployment

## Local full-stack setup

Prerequisites are Java 25, Node.js 26, Docker with Compose, and OpenSSL for generating a local provisioning key. The backend includes the Maven Wrapper.

From the repository root, start PostgreSQL:

```bash
docker compose up -d --wait postgres
```

Start the API in one terminal:

```bash
cd backend
export COOKIE_SECURE=false
export PUBLIC_URL=http://localhost:5173
export PROVISIONING_KEY="$(openssl rand -hex 32)"
./mvnw spring-boot:run
```

Keep the provisioning key in that terminal for owner setup. From the repository root in a second terminal:

```bash
npm --prefix frontend ci
npm --prefix frontend run dev
```

Open [http://localhost:5173/](http://localhost:5173/). Vite proxies API and OAuth requests to the API at `http://localhost:8080`. Set `SHELFSYNC_API_ORIGIN` before starting Vite if the API uses a different address.

Check the API with:

```bash
curl --fail http://localhost:8080/actuator/health
```

Use the [provisioning API](api.md#first-api-session) to create your first owner. The provisioning endpoint is enabled by a key of at least 32 characters. After sign-in, create a branch under **Business & staff**, create an item under **Catalog**, and enter opening stock under **Inventory**. Then open a shift and record a sale. A [sample CSV file](../backend/examples/catalog-import.csv) is available for the catalog import workflow.

## Configuration

| Variable | Purpose |
| --- | --- |
| `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | JDBC URL and credentials. Defaults match the local Compose database. Supply deployment-specific values outside local development. |
| `COOKIE_SECURE` | Defaults to `true`. Use `false` for local HTTP only. |
| `PUBLIC_URL` | Browser-facing origin for emailed links and the default Google callback. |
| `PROVISIONING_KEY` | Enables assisted owner creation. Keep it server-side and unset it when provisioning is no longer needed. |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `MAIL_FROM` | SMTP configuration for staff invitations and password resets. Set transport security for your provider. |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI` | Optional Google OAuth credentials and callback override. Keep credentials on the backend. |
| `CASHIER_DISCOUNT_LIMIT` | Maximum cashier discount percentage. Defaults to 10. |
| `SHELFSYNC_API_ORIGIN` | Vite development proxy target. Defaults to `http://localhost:8080`. |

### Google sign-in

Create a **Web application** OAuth client in Google Cloud and configure its consent screen. In testing mode, add the intended Google account as a test user. [Google OpenID Connect setup](https://developers.google.com/identity/openid-connect/openid-connect)

1. Add the exact browser-facing redirect URI, for example `http://localhost:5173/login/oauth2/code/google`. Use the same hostname and port to open ShelfSync. The production URI should use your HTTPS hostname.
2. Set these backend environment variables before starting Spring Boot. Keep the client secret outside the repository and the frontend bundle.

   ```bash
   export PUBLIC_URL=http://localhost:5173
   export GOOGLE_CLIENT_ID='<your Google OAuth client ID>'
   export GOOGLE_CLIENT_SECRET='<your Google OAuth client secret>'
   ```

   The backend derives its callback from `PUBLIC_URL`. Set `GOOGLE_REDIRECT_URI` only if the callback needs a separate explicit value. Vite already proxies `/oauth2/**` and `/login/oauth2/**` to Spring Boot. Forward both paths to Spring Boot in production alongside `/api/**`.

3. Sign in with your ShelfSync password, open **Account**, and choose **Link Google account**. Choose a Google account with the same verified email. After linking, **Sign in with Google** uses the existing ShelfSync staff membership and branch permissions. If a staff member has an outstanding invitation, accept it before linking.

Without OAuth credentials, password sign-in remains available and the Google button is hidden. Run the PostgreSQL suite to verify account-linking rules using simulated verified identities. A real Google consent flow requires credentials and a test account.

## Build and verification

```bash
npm --prefix frontend ci
npm --prefix frontend run build

cd backend
DATABASE_URL='jdbc:postgresql://localhost:5432/shelfsync_test' \
  DATABASE_USER='<test database user>' \
  DATABASE_PASSWORD='<test database password>' \
  ./mvnw verify
```

Create a dedicated test database before running the backend command. Flyway applies migrations and the HTTP tests write isolated test businesses. Without `DATABASE_URL`, the database-backed tests are skipped. GitHub Actions supplies PostgreSQL for the backend workflow and runs the frontend type check and production build separately.

## Staging and production

Build `frontend/dist/` and the executable Spring Boot JAR. Serve both behind HTTPS on the same origin. Route `/api/**`, `/oauth2/**`, and `/login/oauth2/**` to Spring Boot. Serve the frontend assets and send browser routes to `index.html`.

Use a private PostgreSQL instance, deployment credentials, secure cookies, and a secret manager. Verify health checks, alerts, login throttling, SMTP delivery, and a database restore in staging. Rehearse a sale, receipt print, timeout retry, return, and shift close with the pilot staff and target hardware. Confirm launch-market tax and receipt requirements before using the register for real sales.

The current release assumes an online register, unit quantities, and one recorded payment method per sale. Card or UPI payments are handled outside ShelfSync. Tax calculation, statutory invoicing, offline checkout, integrated payment processing, and SaaS billing are out of the current release. See the [product requirements](../PRD.md) and [module plan](../MODULE-PLAN.md) for pilot scope.
