# ShelfSync

ShelfSync is a new multi-tenant retail POS and inventory backend. The API uses Java 25, Spring Boot 4.2, Spring JDBC, PostgreSQL 18, and Flyway. JDBC keeps stock updates, ledger writes, and row locks explicit. See the [PRD](PRD.md) and [module plan](MODULE-PLAN.md) for the product scope.

## Run locally

From the repository root, with Java 25 and Docker Compose installed:

```bash
docker compose up -d --wait postgres
cd backend
export COOKIE_SECURE=false
export PROVISIONING_KEY="$(openssl rand -hex 32)"
./mvnw spring-boot:run
```

The Compose database credentials are for local development. The API defaults to secure session cookies. Serve it over HTTPS with `COOKIE_SECURE=true` outside local HTTP testing and provide your own `DATABASE_URL`, `DATABASE_USER`, and `DATABASE_PASSWORD`.

Check startup at `GET /actuator/health`. Configure `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, SMTP credentials as required, `MAIL_FROM`, and the frontend's `PUBLIC_URL` to deliver invitation and password reset links. The links carry the token in the fragment for the frontend to pass in the API request body. If an invitation email fails, the owner can resend it from the staff list.

## First API session

All paths below except the health endpoint are relative to `/api/v1`.

1. Call `GET /auth/csrf` and store the session cookie. Send the returned token using its `headerName` on each state-changing request, together with the cookie.
2. Call `POST /provisioning` with the `X-Provisioning-Key` header and JSON fields `businessName`, `currency`, `name`, `email`, and `password`. Use a two-decimal ISO currency such as INR or USD. The provisioning route is disabled by default. Omit the provisioner secret after assisted onboarding when it is unnecessary.
3. Call `POST /auth/login` with `email` and `password`. Keep the updated session cookie. The API returns the signed-in profile.
4. Create a branch, category, and product. Record opening stock, open a shift, and submit a sale with an `Idempotency-Key`.
5. Look up the sale or print its HTML receipt. To test returns, sign in as an owner or branch manager and submit a return against one or more sale lines. Cash returns require an open shift at the selling branch.

## API map

List endpoints that accept an `offset` return up to 100 records at a time.

| Area | Routes |
| --- | --- |
| Identity | `GET /auth/csrf`, `GET /auth/me`, `POST /auth/{login,logout,recover,reset,accept}`, `GET /auth/providers`, `GET/POST /auth/google/link` |
| Staff | `GET /staff`, `POST /staff/invite`, `POST /staff/{id}/resend`, `PUT /staff/{id}` |
| Business and branches | `PATCH /business`, `GET/POST /branches`, `PUT /branches/{id}` |
| Catalog | `GET/POST /categories`, `PUT /categories/{id}`, `GET/POST /products`, `GET/PUT /products/{id}` |
| Stock | `GET /branches/{branch}/stock`, `GET/POST /branches/{branch}/stock/movements`, `PUT /branches/{branch}/stock/{product}/threshold` |
| Shifts | `GET/POST /branches/{branch}/shifts`, `GET /branches/{branch}/shifts/current`, `GET /branches/{branch}/shifts/{id}`, `POST /branches/{branch}/shifts/{id}/close` |
| Sales | `GET/POST /branches/{branch}/sales`, `GET /branches/{branch}/sales/{sale}`, `GET /branches/{branch}/sales/{sale}/receipt` |
| Returns | `POST /branches/{branch}/sales/{sale}/returns`, `GET /branches/{branch}/sales/{sale}/returns/{id}` |
| Customers | `GET/POST /customers`, `PUT /customers/{id}`, `GET /customers/{id}/sales` |
| Transfers | `GET/POST /transfers`, `GET /transfers/{id}`, `GET /transfers/destinations`, `POST /transfers/{id}/{dispatch,receive}` |
| Catalog import | `POST /branches/{branch}/catalog-imports/preview`, `POST /branches/{branch}/catalog-imports` |
| Stock counts | `GET/POST /branches/{branch}/stock-counts`, `GET /branches/{branch}/stock-counts/{id}`, `POST /branches/{branch}/stock-counts/{id}/review?decision=POSTED` or `decision=REJECTED` |
| Purchasing | `GET/POST /suppliers`, `PUT /suppliers/{id}`, `GET/POST /branches/{branch}/purchases`, `GET /branches/{branch}/purchases/{id}`, `POST /branches/{branch}/purchases/{id}/receive` |
| Reporting | `GET /reports/sales`, `GET /reports/top-products`, `GET /audit`, `GET /branches/{branch}/stock?low=true` |

Example sale body:

```json
{
  "shiftId": "11111111-1111-1111-1111-111111111111",
  "lines": [
    {
      "productId": "22222222-2222-2222-2222-222222222222",
      "quantity": 2,
      "expectedPrice": 12.50
    }
  ],
  "discount": { "type": "FIXED", "value": 1.00 },
  "method": "CASH",
  "tendered": 30.00
}
```

Use the actual shift and product IDs from the target branch. Select `CASH`, `CARD`, `UPI`, or `WALLET`. CARD, UPI, and WALLET are payment records for funds handled outside ShelfSync. The pilot limits cashier discounts to 10% by default. Set `CASHIER_DISCOUNT_LIMIT` to configure the percentage. The sale and return routes require a new key per intended operation and the same key and input on retry. Purchase deliveries use an order-scoped delivery reference.

## Import a catalog and opening stock

Owners can use the [CSV template](backend/examples/catalog-import.csv) to prepare a file with up to 250 products. Use the headers in the order shown and keep barcode cells formatted as text so leading zeros survive export. Prices use a decimal point and up to two decimal places. An empty opening quantity imports the product without initializing stock. A zero quantity initializes a zero balance.

1. Send `{"csv":"<CSV contents>"}` to `POST /branches/{branch}/catalog-imports/preview`. Review the row errors and counts. Preview makes no database changes.
2. Send the same CSV and the returned `digest` to `POST /branches/{branch}/catalog-imports`. ShelfSync revalidates it in one transaction. Retrying the same file for the same branch returns the existing import record.
3. Check the branch stock and movement history. Positive opening quantities have an opening movement linked to the import. Existing products can be reused in a new branch if their catalog fields match. Use normal catalog edits and stock adjustments for existing data.

The template defines ShelfSync's input format. Map RetailFlow fields to these columns before importing.

## Verify

Point the test suite at a dedicated PostgreSQL database. The HTTP tests apply Flyway migrations and write isolated test tenants.

```bash
cd backend
DATABASE_URL=jdbc:postgresql://localhost:5432/shelfsync ./mvnw verify
```

The tests cover tenant and branch permissions, sale replays, concurrent last-unit checkout, receipt history, partial-return limits, cash reconciliation, purchase delivery replay, branch transfer replay, rejection of stale stock counts, and catalog import preview, replay, and permission checks. GitHub Actions supplies its own PostgreSQL database.

## Release scope

Pilot checkout assumes an online register, unit quantities, a general printable receipt, and one recorded tender. Confirm tax, invoice numbering, return policy, and printer requirements for the first market before using it for live sales. Taxes and statutory invoice formatting are pending. Later work includes integrated payments and split tender, loyalty, automatic SaaS billing and platform administration, automated RetailFlow export mapping and a scanner interface, weighted goods and batch/expiry, offline sales, and advanced analytics. See the frontend section below for the current browser workflows.

## Frontend

The React and TypeScript app in `frontend/` uses Vite, React Router, and TanStack Query. It includes the public homepage, cashier register, sales and returns, catalog and import, stock management, purchasing, customer records, staff and branch management, and reports. Open `/demo` or use the demo on the sign-in screen to explore it with sample products and an open shift.

With Node.js installed, start the local site from the repository root:

```bash
npm --prefix frontend ci
npm --prefix frontend run dev
```

Open the localhost address printed by Vite. For live checkout, run the backend with `COOKIE_SECURE=false` on localhost using the setup above. Vite proxies `/api` to `http://localhost:8080`. Set `SHELFSYNC_API_ORIGIN` if the API uses another port. After provisioning an owner, create an active branch, product, and opening stock through the API. Sign in with that owner or an assigned cashier.

Run `npm --prefix frontend run build` to check TypeScript and create the production bundle. Serve `frontend/dist/` over HTTPS alongside the same-origin `/api` routes and direct frontend routes to `index.html`. The live register records one tender per sale. For Google sign-in, also proxy the OAuth routes below.


### Frontend layout

- `frontend/src/app/` contains the app router and shared styles.
- `frontend/src/features/` contains the public, auth, register, records, and management screens.
- `frontend/src/shared/` contains the typed API client, common UI, forms, and query helpers.
- `frontend/public/` contains the demo product image and the downloadable CSV template.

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
