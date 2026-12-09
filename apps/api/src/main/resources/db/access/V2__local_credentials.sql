CREATE TABLE fiscal_access.local_credential (
    user_id uuid PRIMARY KEY REFERENCES fiscal_access.app_user(id) ON DELETE CASCADE,
    username varchar(64) NOT NULL UNIQUE,
    password_hash varchar(255) NOT NULL
);
