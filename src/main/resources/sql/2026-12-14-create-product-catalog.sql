ALTER TABLE products
    ADD COLUMN IF NOT EXISTS active BOOLEAN NOT NULL DEFAULT TRUE;

CREATE TABLE IF NOT EXISTS product_catalogs (
    catalog_id BIGSERIAL PRIMARY KEY,
    company_id INTEGER NOT NULL REFERENCES companies(company_id),
    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    value NUMERIC(19, 2) NOT NULL,
    cost NUMERIC(19, 2) NOT NULL DEFAULT 0,
    value_4_installments NUMERIC(19, 2),
    value_6_installments NUMERIC(19, 2),
    value_8_installments NUMERIC(19, 2),
    value_10_installments NUMERIC(19, 2),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_product_catalog_company_name
    ON product_catalogs(company_id, lower(trim(name))) WHERE active = TRUE;

CREATE TABLE IF NOT EXISTS product_catalog_wallets (
    catalog_id BIGINT NOT NULL REFERENCES product_catalogs(catalog_id),
    wallet_id INTEGER NOT NULL REFERENCES wallets(wallet_id),
    product_id BIGINT NOT NULL REFERENCES products(product_id),
    value NUMERIC(19, 2),
    value_4_installments NUMERIC(19, 2),
    value_6_installments NUMERIC(19, 2),
    value_8_installments NUMERIC(19, 2),
    value_10_installments NUMERIC(19, 2),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    PRIMARY KEY (catalog_id, wallet_id),
    UNIQUE (product_id)
);

