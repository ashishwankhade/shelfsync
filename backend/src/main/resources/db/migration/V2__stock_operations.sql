CREATE TABLE stock_transfer (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business,
    source_branch uuid NOT NULL REFERENCES branch, destination_branch uuid NOT NULL REFERENCES branch,
    status text NOT NULL CHECK(status IN ('REQUESTED','IN_TRANSIT','RECEIVED')),
    created_at timestamptz NOT NULL DEFAULT now(), dispatched_at timestamptz, received_at timestamptz,
    CHECK(source_branch<>destination_branch)
);
CREATE TABLE transfer_line (
    transfer_id uuid REFERENCES stock_transfer, product_id uuid REFERENCES product,
    quantity integer NOT NULL CHECK(quantity>0), PRIMARY KEY(transfer_id,product_id)
);
CREATE TABLE supplier (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business,
    name text NOT NULL, email text, active boolean NOT NULL DEFAULT true, UNIQUE(business_id,name)
);
CREATE TABLE purchase_order (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business, branch_id uuid NOT NULL REFERENCES branch,
    supplier_id uuid NOT NULL REFERENCES supplier,
    status text NOT NULL CHECK(status IN ('OPEN','PARTIAL','RECEIVED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE purchase_line (
    order_id uuid REFERENCES purchase_order, product_id uuid REFERENCES product,
    ordered integer NOT NULL CHECK(ordered>0), received integer NOT NULL DEFAULT 0 CHECK(received BETWEEN 0 AND ordered),
    PRIMARY KEY(order_id,product_id)
);
CREATE TABLE purchase_delivery (
    order_id uuid REFERENCES purchase_order, reference text NOT NULL,
    fingerprint text NOT NULL, id uuid NOT NULL UNIQUE, PRIMARY KEY(order_id,reference)
);
CREATE INDEX transfer_by_business ON stock_transfer(business_id,created_at DESC);
CREATE INDEX purchases_by_branch ON purchase_order(branch_id,created_at DESC);
