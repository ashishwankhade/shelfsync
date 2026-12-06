CREATE TABLE stock_count (
    id uuid PRIMARY KEY, branch_id uuid NOT NULL REFERENCES branch,
    submitted_by uuid NOT NULL REFERENCES staff, submitted_at timestamptz NOT NULL DEFAULT now(),
    note text NOT NULL, reviewed_by uuid REFERENCES staff, reviewed_at timestamptz,
    status text NOT NULL CHECK(status IN ('PENDING','POSTED','REJECTED'))
);
CREATE TABLE stock_count_line (
    count_id uuid REFERENCES stock_count, product_id uuid REFERENCES product,
    expected bigint NOT NULL CHECK(expected>=0), counted bigint NOT NULL CHECK(counted>=0),
    PRIMARY KEY(count_id,product_id)
);
CREATE INDEX counts_by_branch ON stock_count(branch_id,submitted_at DESC);
