CREATE TABLE customer (
    id uuid PRIMARY KEY, business_id uuid NOT NULL REFERENCES business,
    name text NOT NULL, email text, phone text, active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(business_id,id)
);
ALTER TABLE sale ADD COLUMN customer_id uuid REFERENCES customer;
CREATE INDEX sales_by_customer ON sale(customer_id,business_date DESC) WHERE customer_id IS NOT NULL;
CREATE INDEX customers_by_business ON customer(business_id,name,id);
