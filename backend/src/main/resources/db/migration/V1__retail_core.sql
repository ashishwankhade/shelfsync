CREATE TABLE business (
    id uuid PRIMARY KEY, name text NOT NULL, currency varchar(3) NOT NULL
);
CREATE TABLE staff (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business,
    email text NOT NULL UNIQUE, name text NOT NULL, password_hash text NOT NULL,
    role text NOT NULL CHECK (role IN ('OWNER','MANAGER','CASHIER')),
    active boolean NOT NULL DEFAULT true, session_version integer NOT NULL DEFAULT 0
);
CREATE TABLE branch (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business,
    code text NOT NULL, name text NOT NULL, zone text NOT NULL, address text NOT NULL DEFAULT '',
    active boolean NOT NULL DEFAULT true, UNIQUE (business_id, code)
);
CREATE TABLE assignment (
    staff_id uuid REFERENCES staff, branch_id uuid REFERENCES branch,
    PRIMARY KEY (staff_id, branch_id)
);
CREATE TABLE staff_token (
    digest text PRIMARY KEY, staff_id uuid NOT NULL REFERENCES staff,
    purpose text NOT NULL CHECK (purpose IN ('INVITE','RESET')),
    expires_at timestamptz NOT NULL
);
CREATE TABLE category (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business, name text NOT NULL,
    active boolean NOT NULL DEFAULT true, UNIQUE (business_id, name)
);
CREATE TABLE product (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business,
    category_id uuid REFERENCES category, sku text NOT NULL, barcode text, name text NOT NULL,
    price numeric(16,2) NOT NULL CHECK (price >= 0), active boolean NOT NULL DEFAULT true,
    UNIQUE (business_id, sku), UNIQUE (business_id, barcode)
);
CREATE TABLE stock (
    branch_id uuid REFERENCES branch, product_id uuid REFERENCES product,
    quantity bigint NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    threshold bigint NOT NULL DEFAULT 0 CHECK (threshold >= 0),
    PRIMARY KEY (branch_id, product_id)
);
CREATE TABLE stock_movement (
    id uuid PRIMARY KEY, branch_id uuid NOT NULL REFERENCES branch, product_id uuid NOT NULL REFERENCES product,
    actor_id uuid NOT NULL REFERENCES staff, delta bigint NOT NULL CHECK (delta <> 0),
    type text NOT NULL, reason text NOT NULL, source_id uuid, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE shift (
    id uuid PRIMARY KEY, branch_id uuid NOT NULL REFERENCES branch, actor_id uuid NOT NULL REFERENCES staff,
    opening numeric(16,2) NOT NULL CHECK(opening >= 0), opened_at timestamptz NOT NULL DEFAULT now(),
    closed_at timestamptz, expected numeric(18,2), counted numeric(16,2), note text
);
CREATE UNIQUE INDEX one_open_shift ON shift (actor_id) WHERE closed_at IS NULL;
CREATE TABLE sale (
    id uuid PRIMARY KEY, branch_id uuid NOT NULL REFERENCES branch, shift_id uuid NOT NULL REFERENCES shift,
    actor_id uuid NOT NULL REFERENCES staff, receipt bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    business_date date NOT NULL, created_at timestamptz NOT NULL DEFAULT now(),
    currency varchar(3) NOT NULL, total numeric(16,2) NOT NULL CHECK(total >= 0),
    discount numeric(16,2) NOT NULL CHECK(discount >= 0), note text,
    receipt_business text NOT NULL, receipt_branch text NOT NULL, receipt_address text NOT NULL
);
CREATE TABLE sale_line (
    id uuid PRIMARY KEY, sale_id uuid NOT NULL REFERENCES sale, product_id uuid NOT NULL REFERENCES product,
    name text NOT NULL, sku text NOT NULL, quantity integer NOT NULL CHECK(quantity > 0),
    price numeric(16,2) NOT NULL, net numeric(16,2) NOT NULL CHECK(net >= 0), UNIQUE(sale_id, product_id)
);
CREATE TABLE payment (
    sale_id uuid PRIMARY KEY REFERENCES sale, method text NOT NULL CHECK(method IN ('CASH','CARD','UPI','WALLET')),
    amount numeric(16,2) NOT NULL, tendered numeric(16,2), reference text
);
CREATE TABLE returned_sale (
    id uuid PRIMARY KEY, sale_id uuid NOT NULL REFERENCES sale, branch_id uuid NOT NULL REFERENCES branch,
    actor_id uuid NOT NULL REFERENCES staff, shift_id uuid REFERENCES shift, reason text NOT NULL,
    business_date date NOT NULL, total numeric(16,2) NOT NULL CHECK(total >= 0),
    method text NOT NULL CHECK(method IN ('CASH','CARD','UPI','WALLET')), created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE return_line (
    return_id uuid REFERENCES returned_sale, sale_line_id uuid REFERENCES sale_line,
    quantity integer NOT NULL CHECK(quantity > 0), amount numeric(16,2) NOT NULL CHECK(amount >= 0),
    restock boolean NOT NULL, PRIMARY KEY(return_id, sale_line_id)
);
CREATE TABLE request_key (
    actor_id uuid REFERENCES staff, operation text NOT NULL, key text NOT NULL,
    fingerprint text NOT NULL, result_id uuid, PRIMARY KEY(actor_id, operation, key)
);
CREATE TABLE audit_event (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business, branch_id uuid REFERENCES branch,
    actor_id uuid NOT NULL REFERENCES staff, action text NOT NULL, entity_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX movements_by_branch ON stock_movement (branch_id, product_id, created_at DESC);
CREATE INDEX sales_by_branch_date ON sale (branch_id, business_date);
CREATE INDEX returns_by_branch_date ON returned_sale (branch_id, business_date);
CREATE INDEX returns_by_sale ON returned_sale (sale_id);
CREATE INDEX sales_by_shift ON sale (shift_id);
CREATE INDEX returns_by_shift ON returned_sale (shift_id);
