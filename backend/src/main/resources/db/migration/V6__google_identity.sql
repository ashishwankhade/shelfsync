CREATE TABLE google_identity (
    subject text PRIMARY KEY,
    staff_id uuid NOT NULL UNIQUE REFERENCES staff,
    linked_at timestamptz NOT NULL DEFAULT now()
);
