# ShelfSync

**A multi-tenant point-of-sale and inventory system for independent retailers.**

ShelfSync connects the cashier register to the stock ledger and cash drawer. A cashier can scan products, record a payment, and issue a receipt. A manager can trace the stock change, handle a return, and reconcile the shift. Each business shares a catalog across its branches while quantities, sales, and tills stay branch-specific.

[Try it locally](#try-it-locally) · [Architecture](#architecture) · [API](docs/api.md) · [Deployment guide](docs/development.md#staging-and-production)

![ShelfSync cashier register showing barcode search, product cards, and the current sale](docs/screenshots/register.png)

[Public homepage](docs/screenshots/homepage.png) · [Mobile register](docs/screenshots/mobile-register.png)

## What you can do

| Workspace | Features |
| --- | --- |
| Cashier | Open and close shifts, scan or search products, apply discounts, attach a customer, record payment, and print or reprint receipts. |
| Branch manager | Receive and adjust stock, review stock counts, manage transfers and purchase orders, record partial or full returns, and review shift discrepancies. |
| Business owner | Manage branches, staff assignments, products, categories, CSV catalog imports, suppliers, and branch sales reports. |

Password sign-in and optional Google account linking use the same staff membership and branch permissions. The local demo includes sample products and a simulated register for exploring the workflow.

## Engineering highlights

- **Transactional checkout.** A sale, its payment record, stock deductions, and stock movements commit together. A PostgreSQL integration test verifies that two registers competing for the last unit produce one successful sale.
- **Retry-safe sales and returns.** The API uses idempotency keys. When a response is lost, the register can retry with the original key after a page refresh. The server returns the recorded result for the same request.
- **Accurate receipts and refunds.** The backend uses decimal arithmetic and preserves the original sale details. Partial returns are capped at the purchased quantity and amount. Sellable returns post inventory movements.
- **Tenant and branch isolation.** The API checks roles and branch assignment on protected operations. Stock adjustments and manager actions leave records for review.
- **Cash reconciliation.** Expected cash follows the opening float, cash sales, and cash refunds paid from that shift. Managers can compare the expected and counted amounts.

## Architecture

```mermaid
flowchart LR
    Register["Cashier register"]
    Manager["Management workspace"]
    API["Spring Boot REST API"]
    DB[("PostgreSQL")]

    Register --> API
    Manager --> API
    API -->|"Spring JDBC · transactions · stock ledger"| DB
```

| Layer | Stack |
| --- | --- |
| Frontend | React, TypeScript, Vite, React Router, TanStack Query |
| Backend | Java 25, Spring Boot 4.2, Spring Security, Spring JDBC |
| Data | PostgreSQL 18, Flyway migrations |
| Delivery | Maven Wrapper, npm lockfile, Docker Compose for local PostgreSQL, GitHub Actions |

The frontend is organized into `app`, `features`, and `shared`. The Java backend groups retail workflows by domain in a single service. Explicit SQL keeps row locks, balance updates, and ledger writes visible in the checkout and stock workflows.

## Try it locally

Use Node.js 26 for the demo:

```bash
git clone https://github.com/ashishwankhade/shelfsync.git
cd shelfsync
npm --prefix frontend ci
npm --prefix frontend run dev
```

Open [http://localhost:5173/demo](http://localhost:5173/demo). Try adding a product, recording a sample payment, and finding the completed sale in **Sales history**. The demo runs without Java, PostgreSQL, or an account.

For a database-backed sale, follow the [full-stack setup](docs/development.md#local-full-stack-setup) and [first-owner provisioning](docs/api.md#first-api-session).

## Verification

GitHub Actions defines separate [frontend](.github/workflows/frontend.yml) and [backend](.github/workflows/backend.yml) workflows. The backend suite uses PostgreSQL to exercise checkout concurrency, retry handling, tenant permissions, returns, shift reconciliation, inventory transfers and purchasing, CSV import, and Google identity linking. See the [verification commands](docs/development.md#build-and-verification).

## Release status

ShelfSync is a working MVP intended for demos and staging. Pilot checkout assumes an online register, unit quantities, and a single recorded tender. Payment processing is handled externally. Before live sales, confirm launch-market tax and invoice rules, configure production hosting and recovery, and verify the full operating cycle with store staff and hardware. See the [deployment guide](docs/development.md#staging-and-production) and [product requirements](PRD.md).
