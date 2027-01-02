-- Keys the app creates for itself, shared by every running copy.
CREATE TABLE app_secrets (
    name       VARCHAR(50)  PRIMARY KEY,
    value      VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
