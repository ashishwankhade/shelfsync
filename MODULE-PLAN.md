# ShelfSync Module and Delivery Plan

**Planning draft · Companion to the [PRD](PRD.md)**

ShelfSync v1 supports the full daily cycle for a multi-branch retailer. An owner sets up the business, a manager receives stock, a cashier sells it and issues a receipt, and the branch reconciles its stock and cash. The pilot uses assisted onboarding, one currency per business, unit-based products, recorded payments, and an active connection to the service. These are proposed scope choices for review.

## 1. Business setup and branch settings

- **Users and screens.** Assisted setup provisions the business and its first owner. The owner sees business settings, a branch list, branch details, and a branch selector. A manager sees assigned branches. A cashier enters the assigned branch for the current shift.
- **Features.** Create and edit the business profile and receipt details. Add a branch with a unique code, name, address, and time zone. Deactivate a branch after resolving open shifts and remaining stock. Preserve branch identity on historical records.
- **Rules.** Products belong to the business and balances belong to the branch. Branch selection filters the interface and the API verifies access independently. A branch's business date uses its configured time zone.
- **Acceptance.** A second branch can sell the same catalog item from its own balance. An owner can review both branches. A manager assigned to only one sees that branch alone.

## 2. Sign-in, staff, and permissions

- **Screens.** Sign-in, invite acceptance, password reset, staff list, staff detail, and role and branch assignment.
- **Workflow.** An owner invites staff by email. Staff accept a single-use, expiring invitation and sign in. The owner can resend outstanding invites, change assignments, and deactivate a staff member. A password reset uses a single-use, expiring link.
- **Access.** Owners manage business settings, catalog, branches, staff, and all branch reports. Managers receive and adjust stock, authorize returns, and review tills, orders, and reports for assigned branches. Cashiers run their own shifts and sales and can look up branch receipts. Launch assumption is one business membership per user, with managers assignable to multiple branches.
- **Acceptance.** Revoked privileges take effect on subsequent requests. Cross-business access and unauthorized branch operations are rejected by the API. A staff deactivation preserves the actor on historical sales and adjustments. The business must retain an active owner.

## 3. Catalog and pricing

- **Screens.** Product list, product editor, category list, and product details with branch availability.
- **Features.** Search by name, SKU, or barcode. Filter by category and active status. Create and edit product name, category, SKU, optional barcode, and selling price. Archive and restore products and categories. Categories organize the catalog across branches.
- **Rules.** SKU and assigned barcode are unique within the business. Prices use decimal amounts and the business currency. Archive blocks new sales and preserves historical sales, returns, and any remaining stock. Archived categories with active products require reassignment first.
- **Acceptance.** Duplicate identifiers are rejected with field-level feedback. A price change applies to subsequent sales and historical receipts retain their saved prices. An archived product remains available for an eligible return.

## 4. Branch stock and movement history

- **Screens.** Branch stock list, low-stock filter, product stock details, receive or adjust form, and movement history.
- **Features.** Enter opening stock, record receipts with a reference, adjust quantities after a count or damage event, and set a product-specific low-stock threshold for each branch. Show the current quantity and a chronological record of the actor, quantity change, reason, and source.
- **Rules.** Every stock change produces a ledger entry. Opening stock, receiving, adjustments, sales, and restocked returns use the same stock rules. A correction posts a new movement. Sales and adjustments cannot drive sellable stock below zero. Low stock means quantity at or below the configured threshold.
- **Acceptance.** Receiving ten units, selling three, and restocking one returned unit leaves eight available with traceable movements. If two transactions compete for the last unit, exactly one succeeds.

## 5. Cashier terminal and checkout

- **Screens.** Register, cart, payment dialog, sale confirmation, and receipt.
- **Workflow.** Open a shift, search or scan items, adjust quantities, apply a permitted fixed or percentage discount, review the total, record one payment method, and print the receipt. The cashier can enter cash tendered and see change due. Cash and external non-cash payments are recorded after the cashier confirms payment. The launch market determines available methods.
- **Rules.** The API validates branch, open shift, product availability, quantities, current prices, and discount permissions. It computes totals using decimal arithmetic and applies the business's rounding policy. If pricing changed since review, the cashier confirms updated totals. An order, its payment record, and stock movements commit together. A repeat submission with the same request key returns the original result. A failed submission preserves the cart.
- **Acceptance.** A cashier can finish the purchase using a scanner and keyboard. A timeout retry yields one sale, one payment record, and one set of stock movements. If the connection drops, the screen communicates the uncertain status and retries with the original key.

## 6. Sales history and receipts

- **Screens.** Order history, order detail, and printable receipt.
- **Features.** Search by receipt number and filter by branch, business date, cashier, and return status. Review line items and payment method, see linked returns, and reprint past receipts.
- **Rules.** Store the displayed item name, SKU, purchase quantity, original price, discount, and relevant tax breakdown on each sale. Assign a stable receipt number. Decide numbering format, document fields, and paper sizes for the pilot before finalizing the receipt.
- **Acceptance.** Reprinting an old sale reproduces its original totals after catalog edits. Receipt lookup respects branch permissions. Printer failure offers reprint from the existing sale.

## 7. Returns and refunds

- **Screens.** Start return from order detail, item and quantity selection, refund and stock disposition review, and return confirmation.
- **Workflow.** A manager finds the original sale, selects items and quantities, records a reason and stock disposition, and confirms the refund has been handled. A restockable item returns to sellable inventory. A damaged item is recorded on the return and leaves sellable stock unchanged.
- **Rules.** Validate remaining returnable quantities and calculate refunds from original saved amounts, including discounts and any applicable tax allocation. Cap aggregate refunds at the amount paid. Default to the original payment method for recording the refund. A cash refund requires an open shift to associate the payout with the correct drawer. Post the return, applicable stock movements, and refund record together.
- **Acceptance.** Two partial returns cannot exceed the original quantity even when submitted concurrently. Repeating the same request creates one refund. A cash return for yesterday's sale affects today's drawer when today's shift pays it.
- **Open policy.** Confirm the return window, cross-branch returns, and whether cashiers can request manager approval in the terminal. The draft assumes returns are processed by managers at the original branch.

## 8. Cashier shifts and reconciliation

- **Screens.** Open shift, active shift, close shift, and manager shift history.
- **Workflow.** Cashier enters opening float, makes sales, and counts cash at close. The system records expected cash, counted cash, discrepancy, and an optional note. Managers review exceptions and payment-method breakdowns.
- **Rules.** One active shift per cashier at a time. Shift close and checkout must produce a consistent cutoff. Expected cash equals opening float plus cash sales less cash refunds paid by that shift. A closed shift keeps its recorded totals. Drawer sharing, cash drops, and paid-outs are later candidates.
- **Acceptance.** With an opening float of 100, cash sales of 70, and cash refunds of 15, expected cash is 155. A count of 150 shows a shortage of 5. Non-cash sales have no effect on that calculation.

## 9. Dashboards and reports

- **Screens.** Owner overview, branch overview, daily sales report, payments breakdown, low-stock report, and shift discrepancies.
- **Features.** Filter by branch and local business date, with drill-down from totals to sales or shifts. Show recorded sales after discounts, refunds posted in the selected period, net sales, transaction counts, and payment totals. Display branch-local periods when aggregating across time zones.
- **Rules.** Daily operational reporting attributes a sale to its sale date and a refund to its posting date. Net sales equals sales after discounts less refunds for the chosen period. Define separate tax and pre-tax measures once the market is selected.
- **Acceptance.** Report totals match underlying records across multiple branches and around midnight. A refund on a later day appears on the refund date and remains linked to the original order.

## 10. Audit history and operational support

- **Features.** Record role changes, stock edits, sales, returns, and shift closes with actor, time, and entity references. Expose records through the relevant manager screens. Give each failed API request a reference that support can use to find diagnostic logs.
- **Operations.** Plan an assisted onboarding checklist, sample store data for demos, a staging environment, database backups, and a tested restore procedure. Protect sessions, redact authentication and payment-sensitive data from logs, and store only the payment information needed for recording.
- **Acceptance.** A manager can explain a discrepancy using the linked movement and staff history. A staging restore recovers sales, inventory, and shifts. Invitation and reset emails work in the pilot environment.

## New frontend design plan

| Surface | Layout and behavior | Prototype to review |
| --- | --- | --- |
| Cashier terminal | Prominent scan and search, cart beside product results on desktop, reachable cart on tablet, persistent total and payment action, visible keyboard focus | Start shift → scan → discount → payment → receipt |
| Management workspace | Side navigation, persistent branch context, searchable tables, detail views, and a stock adjustment form that previews the resulting quantity | New product → receive stock → inspect movement |
| Returns and reconciliation | Original sale and return details together, explicit restock action, clear comparison of expected and counted cash | Partial return → verify stock → close shift |
| Shared components | Typography, colour, spacing, input states, accessibility, and consistent loading, empty, error, and retry behavior | Responsive layouts and keyboard walkthrough |

Review the prototypes with a cashier and a branch manager. Check scanner input, tablet touch targets, keyboard navigation, receipt readability, connection loss, and permission errors alongside the main flows.

## Technical plan

- **Frontend.** Use the React and TypeScript stack proposed in the PRD. Keep transient cart state local to the register and use TanStack Query for server-backed inventory and order data. Verify the cart against the API when completing a sale.
- **Backend.** Use one Java and Spring Boot application with business modules for identities, catalog, inventory, sales, returns, shifts, and reporting. Publish a versioned REST contract with structured validation and conflict responses. Verify tenant and branch scope for reads and writes.
- **Data.** Use PostgreSQL and Flyway. Core records are business, branch, user membership, branch assignment, product, category, stock balance, stock movement, shift, sale, sale line, payment record, return, return line, and audit event. Enforce uniqueness for identifiers and stock balances at the database. Protect concurrent sales and returns with transactional updates and database constraints.
- **Delivery.** Plan one repository with frontend and backend directories, CI checks, migrations, and reproducible local setup. Test rounding and permissions, database concurrency and rollback, and browser flows from scan to receipt and shift close. Verify final dependency and hosting compatibility at setup.

## Later modules and what they add

| Module | Proposed behavior and dependency |
| --- | --- |
| Branch transfers | Request, dispatch, and receive stock. In-transit quantities bridge dispatch and receipt using the stock ledger. |
| Suppliers and purchasing | Manage suppliers and purchase orders, receive full or partial deliveries, and link each receipt to its purchase order. |
| Customer profiles and loyalty | Optionally associate a customer with a sale, show purchase history, and record reward accrual and redemption. Define customer data policies first. |
| SaaS onboarding and billing | Self-service business creation, platform administration, plans, subscriptions, and billing lifecycle. Depends on agreed pricing and provider. |
| Integrated payments and split tender | Authorize and refund payments through a provider, handle callbacks and reconciliation, and support multiple tenders on one sale. |
| Offline checkout | Persist pending sales locally and define stock, duplicate, and conflict rules for reconnection. |
| Advanced analytics | Compare periods and branches and add product or cashier performance metrics once reporting definitions are stable. |

## Proposed delivery sequence

1. **Agree on pilot scope and design.** Confirm the decisions below, review screen prototypes, and approve v1 acceptance criteria.
2. **Establish the foundation.** Business setup, sign-in, roles, branches, catalog, and stock movements. Demonstrate two branches using the same catalog with independent stock.
3. **Complete the sales cycle.** Open a shift, sell stock, handle retries, print a receipt, and close the shift. Verify the last-unit and shift cutoff cases.
4. **Complete returns and reporting.** Process a partial return, reconcile cash, and verify report totals from the original sale and refund.
5. **Prepare a pilot.** Run the complete workflow with staff and target hardware, verify backups and permissions, and measure checkout time, stock discrepancies, and unresolved cash discrepancies. Use the results to set pilot targets and fix blocking issues before live sales.

## Decisions to make together

| Decision | Draft position |
| --- | --- |
| First market, tax, and receipt format | One currency per business. Confirm the first market, tax and rounding rules, required receipt fields, and launch payment methods before designing checkout in detail. |
| Transfers and purchasing | Schedule both after v1 unless moving stock between branches is essential to the first pilot. |
| RetailFlow data | Start with a fresh catalog and opening balances. Confirm whether to include a one-time import and which records to take. |
| Cashier and manager policies | Confirm discount limits, approvals, return rules, and whether cashiers need multiple branch assignments. |
| Pilot hardware | Confirm device sizes, scanner input method, and receipt printer models and paper sizes. |
