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
| Identity | `GET /auth/csrf`, `GET /auth/me`, `POST /auth/{login,logout,recover,reset,accept}` |
| Staff | `GET /staff`, `POST /staff/invite`, `POST /staff/{id}/resend`, `PUT /staff/{id}` |
| Business and branches | `PATCH /business`, `GET/POST /branches`, `PUT /branches/{id}` |
| Catalog | `GET/POST /categories`, `PUT /categories/{id}`, `GET/POST /products`, `GET/PUT /products/{id}` |
| Stock | `GET /branches/{branch}/stock`, `GET/POST /branches/{branch}/stock/movements`, `PUT /branches/{branch}/stock/{product}/threshold` |
| Shifts | `GET/POST /branches/{branch}/shifts`, `GET /branches/{branch}/shifts/current`, `GET /branches/{branch}/shifts/{id}`, `POST /branches/{branch}/shifts/{id}/close` |
| Sales | `GET/POST /branches/{branch}/sales`, `GET /branches/{branch}/sales/{sale}`, `GET /branches/{branch}/sales/{sale}/receipt` |
| Returns | `POST /branches/{branch}/sales/{sale}/returns`, `GET /branches/{branch}/sales/{sale}/returns/{id}` |
| Customers | `GET/POST /customers`, `PUT /customers/{id}`, `GET /customers/{id}/sales` |
| Transfers | `GET/POST /transfers`, `GET /transfers/{id}`, `POST /transfers/{id}/{dispatch,receive}` |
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

## Verify

Point the test suite at a dedicated PostgreSQL database. The HTTP tests apply Flyway migrations and write isolated test tenants.

```bash
cd backend
DATABASE_URL=jdbc:postgresql://localhost:5432/shelfsync ./mvnw verify
```

The tests cover tenant and branch permissions, sale replays, concurrent last-unit checkout, receipt history, partial-return limits, cash reconciliation, purchase delivery replay, branch transfer replay, and rejection of stale stock counts. GitHub Actions supplies its own PostgreSQL database.

## Release scope

Pilot checkout assumes an online register, unit quantities, a general printable receipt, and one recorded tender. Confirm tax, invoice numbering, return policy, and printer requirements for the first market before using it for live sales. Taxes and statutory invoice formatting are pending. Later work includes integrated payments and split tender, loyalty, automatic SaaS billing and platform administration, bulk imports and a scanner interface, weighted goods and batch/expiry, offline sales, and advanced analytics. There is no frontend in this backend delivery.
