-- Migration:   V0001__create_reference_data.sql
-- Service:     account-service (database account, schema account)
-- Purpose:     Create the markets the bank operates in and the products customers can open in each.
-- Objects:     + table market, + table product, + index product_market_code, their rows, SELECT for
--              account_app
-- Normal form: BCNF. market: code -> currency_code, identifier_kind, country_name. product: code ->
--              type_code, market_code, display_name; a product's currency and kind of account number
--              follow from its market, so they are not stored on the product (that would be a transitive
--              dependency), nor on accounts.
-- Invariants:  codes have a fixed shape; a market's account numbers are IBAN or CLABE and a product is
--              CURRENT or SAVINGS (CHECK, closed sets from the front-end's contract); every product
--              belongs to a market (foreign key). The service only reads these tables: they change by
--              migration (account_app has SELECT only).
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (first migration).
-- Rollback:    forward only; drop both tables in a new migration before anything references them.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE market (
    code            text NOT NULL,
    country_name    text NOT NULL,
    currency_code   text NOT NULL,
    identifier_kind text NOT NULL,
    CONSTRAINT market_pkey PRIMARY KEY (code),
    CONSTRAINT market_code_format CHECK (code ~ '^[A-Z]{2}$'),
    CONSTRAINT market_currency_code_format CHECK (currency_code ~ '^[A-Z]{3}$'),
    CONSTRAINT market_identifier_kind_known CHECK (identifier_kind IN ('IBAN', 'CLABE'))
);

CREATE TABLE product (
    code         text NOT NULL,
    type_code    text NOT NULL,
    market_code  text NOT NULL,
    display_name text NOT NULL,
    CONSTRAINT product_pkey PRIMARY KEY (code),
    CONSTRAINT product_market_fkey FOREIGN KEY (market_code) REFERENCES market (code),
    CONSTRAINT product_code_format CHECK (code ~ '^[A-Z][A-Z_]*$'),
    CONSTRAINT product_type_known CHECK (type_code IN ('CURRENT', 'SAVINGS')),
    CONSTRAINT product_display_name_not_blank CHECK (btrim(display_name) <> '')
);

-- Supports the foreign key to market.
CREATE INDEX product_market_code ON product (market_code);

INSERT INTO market (code, country_name, currency_code, identifier_kind) VALUES
('ES', 'Spain', 'EUR', 'IBAN'),
('MX', 'Mexico', 'MXN', 'CLABE');

INSERT INTO product (code, type_code, market_code, display_name) VALUES
('ES_CURRENT', 'CURRENT', 'ES', 'Current account'),
('ES_SAVINGS', 'SAVINGS', 'ES', 'Savings account'),
('MX_CURRENT', 'CURRENT', 'MX', 'Current account'),
('MX_SAVINGS', 'SAVINGS', 'MX', 'Savings account');

COMMENT ON TABLE market IS 'Countries the bank operates in, with their currency and kind of account number.';
COMMENT ON COLUMN market.code IS 'ISO 3166-1 alpha-2 country code.';
COMMENT ON COLUMN market.country_name IS 'English name of the country.';
COMMENT ON COLUMN market.currency_code IS 'ISO 4217 currency of the accounts opened in the market.';
COMMENT ON COLUMN market.identifier_kind IS 'Domestic account numbers of the market: IBAN (Spain) or CLABE (Mexico).';

COMMENT ON TABLE product IS 'What customers can open: a current or savings account in one market.';
COMMENT ON COLUMN product.code IS 'Code of the product, for example ES_CURRENT.';
COMMENT ON COLUMN product.type_code IS 'CURRENT or SAVINGS, the account types of the front-end''s contract.';
COMMENT ON COLUMN product.market_code IS 'Market of the product, which gives its currency and account numbers.';
COMMENT ON COLUMN product.display_name IS 'Name customers see, and the account''s name until they give it a nickname.';

GRANT SELECT ON market, product TO account_app;
