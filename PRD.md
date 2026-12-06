# ShelfSync Product Requirements Document

**Draft 0.1 · December 6, 2026**

ShelfSync is a new web-based point of sale and inventory product for independent retailers with one or more locations. A cashier can complete a sale and issue a receipt while the same transaction updates branch inventory. Managers can trace changes in stock and reconcile each shift. ShelfSync will have its own repository and a new frontend design. [RetailFlow reference](https://github.com/ashishwankhade/retailflow-saas-pos/tree/3536c73)

## Users and access

- **Cashier** works in an assigned branch, opens and closes shifts, checks out customers, and looks up receipts.
- **Branch manager** manages branch stock, approves returns, and reviews shifts and sales for that branch.
- **Business owner** manages the shared catalog, branches, staff assignments, and reporting across their business.

Each business is a tenant. Its branches share a catalog and track stock separately. The first pilot uses assisted business setup.

## First release

| Feature | Required workflow |
| --- | --- |
| Business and staff | Sign in, create branches, invite staff, and assign roles and branch access. |
| Catalog | Create, edit, and archive products and categories. Identify products with an SKU and optional barcode. Set selling prices and search the catalog. |
| Branch inventory | Record opening stock, stock received, and adjustments with a reason. Set low-stock thresholds. See available quantities and the history of staff, timestamps, and source transactions behind changes. |
| Cashier checkout | Open a shift, scan a barcode or search by name or SKU, edit quantities, apply a discount, record a payment method, and issue a printable receipt. Assign one payment method per sale. |
| Sales and returns | Look up past sales and reprint receipts. Authorized staff can return some or all items and record whether each item goes back into stock. |
| Shift reconciliation | Capture opening cash and closing counted cash. Show expected cash, refunds, and discrepancies. Keep non-cash totals separately. |
| Reporting | Filter daily sales, returns, net sales, and payment totals by branch and date. Review low-stock products by branch. |

### Later releases

Branch transfers, supplier records and purchase orders, customer profiles and loyalty, self-service SaaS subscriptions, integrated payment processing, split tenders, offline checkout, and advanced analytics.

## Business rules and release acceptance

- **Sale and stock**. Save the sale, stock deduction, and stock history in one database transaction. When two cashiers try to sell the last unit, one sale succeeds and the other gets an actionable stock message. Retrying a sale after a timeout returns the original result for the same request key.
- **Money**. Compute totals on the server using decimal arithmetic and persist the unit price and discounts on the sale. Historical receipts retain their original totals when the catalog changes. A discount cannot make the order total negative.
- **Returns**. Use the original discounted sale amount to calculate refunds. Track cumulative returned quantities across partial returns. An item returned as damaged leaves sellable stock unchanged. Repeating the same return request creates one return.
- **Shift close**. Require an open shift for checkout. Expected cash equals opening float plus cash sales less cash refunds recorded in the shift. Save the counted amount and the difference at close.
- **Access**. Enforce business and branch permissions on the API. Automated tests cover cross-business access and branch-level role restrictions.

## New frontend design

Use a shared component system with two layouts. The cashier terminal is optimized for keyboard and touch on desktop and tablet. It keeps product search, the cart, the total, and the payment action visible throughout checkout. On smaller screens, the cart remains accessible while browsing products. A failed sale preserves the cart for correction or retry.

The management workspace uses compact tables, filters, and a visible branch selector. Put daily sales, cash discrepancies, and low stock at the top of the relevant dashboards. All primary workflows support visible keyboard focus, readable errors, and clear loading and empty states.

Design the checkout, inventory list and adjustment form, and shift close screens first. Validate the flow from scanning a product to printing the receipt and checking the resulting stock movement.

## Proposed technology

| Layer | Choice and purpose |
| --- | --- |
| Frontend | React 19.3, TypeScript, Vite 8.4, and Node.js 26 LTS. React Router for navigation, TanStack Query for server data, and Tailwind CSS with accessible component primitives and custom design tokens. [React release](https://react.dev/blog/2026/09/09/react-19-3), [Vite releases](https://vite.dev/releases.html), [Node.js releases](https://nodejs.org/en/about/previous-releases) |
| Backend | Java 25 LTS, Spring Boot 4.2, Maven Wrapper, Spring Security, and Spring Data JPA. One REST API organized by business feature. Use server-side sessions and secure cookies for the same-origin web app. [Java support](https://www.oracle.com/java/technologies/java-se-support-roadmap.html), [Spring Boot](https://spring.io/projects/spring-boot/) |
| Database | PostgreSQL 19 with Flyway migrations. Use relational constraints and transactions for branch stock, sales, returns, and shift records. Verify supported PostgreSQL versions on the chosen deployment provider. [PostgreSQL version policy](https://www.postgresql.org/support/versioning/) |
| Tests and delivery | JUnit and Testcontainers for API and database flows, Vitest for frontend logic, Playwright for cashier and manager workflows, Docker Compose for local development, and GitHub Actions for CI. |

Use one ShelfSync repository with separate frontend and backend directories. Pin compatible stable patch versions at setup and run the main checkout flow against PostgreSQL in CI.

## Delivery milestones

1. **Design and foundation** — approve key screens, establish tenant access, and create the catalog and branch inventory model.
2. **Sell and reconcile** — complete checkout, stock deduction, receipts, and shift close.
3. **Return and report** — complete partial returns, low-stock views, reporting, and pilot acceptance tests.

## Pilot measures

Measure checkout time from the first scan to receipt, stock discrepancies during branch counts, and unresolved shift cash discrepancies. Establish baselines in the pilot and use them to set release targets. The pilot must pass the acceptance cases above before handling live sales.

## Decisions before implementation

1. **Launch market** — Which currency, tax rules, and receipt fields does the first pilot require? If the pilot is in India, confirm whether GST invoicing and UPI payment recording are launch requirements.
2. **Inventory scope** — Is branch stock receiving and adjustment enough for v1, or are branch transfers essential to the pilot?
3. **RetailFlow data** — Will the first stores start with a new catalog, or should ShelfSync import existing products and opening stock?
