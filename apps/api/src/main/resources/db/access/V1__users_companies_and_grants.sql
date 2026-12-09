CREATE SCHEMA fiscal_access;

CREATE TABLE fiscal_access.app_user (
    id uuid PRIMARY KEY,
    name varchar(120) NOT NULL
);

CREATE TABLE fiscal_access.company (
    id uuid PRIMARY KEY,
    cnpj varchar(14) NOT NULL UNIQUE,
    name varchar(160) NOT NULL,
    CONSTRAINT company_cnpj_format CHECK (cnpj ~ '^[0-9A-Z]{12}[0-9]{2}$')
);

CREATE TABLE fiscal_access.company_access (
    user_id uuid NOT NULL REFERENCES fiscal_access.app_user(id) ON DELETE CASCADE,
    company_id uuid NOT NULL REFERENCES fiscal_access.company(id) ON DELETE RESTRICT,
    PRIMARY KEY (user_id, company_id)
);

CREATE INDEX company_access_company_idx ON fiscal_access.company_access(company_id);
