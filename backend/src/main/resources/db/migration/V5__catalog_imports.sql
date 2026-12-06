CREATE TABLE catalog_import (
    id uuid PRIMARY KEY,
    branch_id uuid NOT NULL REFERENCES branch,
    actor_id uuid NOT NULL REFERENCES staff,
    digest varchar(64) NOT NULL,
    products_created integer NOT NULL CHECK (products_created>=0),
    opening_balances_created integer NOT NULL CHECK (opening_balances_created>=0),
    imported_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (branch_id,digest)
);
