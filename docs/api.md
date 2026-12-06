# API and catalog import

ShelfSync exposes a session-authenticated JSON API under `/api/v1`. Request a CSRF token before a write and keep the session cookie across requests. The API enforces business and branch scope for authenticated operations. Start the backend using the [development guide](development.md).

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

Owners can use the [CSV template](../backend/examples/catalog-import.csv) to prepare a file with up to 250 products. Use the headers in the order shown and keep barcode cells formatted as text so leading zeros survive export. Prices use a decimal point and up to two decimal places. An empty opening quantity imports the product without initializing stock. A zero quantity initializes a zero balance.

1. Send `{"csv":"<CSV contents>"}` to `POST /branches/{branch}/catalog-imports/preview`. Review the row errors and counts. Preview makes no database changes.
2. Send the same CSV and the returned `digest` to `POST /branches/{branch}/catalog-imports`. ShelfSync revalidates it in one transaction. Retrying the same file for the same branch returns the existing import record.
3. Check the branch stock and movement history. Positive opening quantities have an opening movement linked to the import. Existing products can be reused in a new branch if their catalog fields match. Use normal catalog edits and stock adjustments for existing data.

The template defines ShelfSync's input format. Map RetailFlow fields to these columns before importing.
