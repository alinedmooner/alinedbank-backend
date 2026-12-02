-- Migration:   V0001__create_customer.sql
-- Service:     customer-service (database customer, schema customer)
-- Purpose:     Create customers and their KYC file: personal details, identity verifications and their
--              decisions, consents to the legal documents and marketing choices, kept as versions.
-- Objects:     + tables legal_document (and its rows), customer, customer_status_change, personal_details,
--              identity_verification, identity_verification_decision, consent, marketing_preference,
--              + indexes customer_status_change_customer, identity_verification_customer,
--              consent_document, grants to customer_app
-- Normal form: BCNF. legal_document: (document_type, document_version) -> url, effective_from. customer: id ->
--              status, market_code, registered_at; id is the customer's Keycloak subject. Every KYC record
--              is keyed by its customer and a version or its own id, and depends on that key alone. A
--              verification's status is not stored: it is IN_PROGRESS until its decision row exists.
-- Invariants:  statuses and markets come from closed sets (CHECK); a verification has at most one decision
--              (primary key) and the decisions are APPROVED, REJECTED or MANUAL_REVIEW (CHECK); a consent
--              names a legal document that exists (foreign key). The KYC file is append-only: customer_app may
--              only SELECT and INSERT it; of a customer it may change only the status and the market.
-- Locks:       none (first migration).
-- Phase:       expand.
-- Compatible with the previous application version: yes (first migration).
-- Rollback:    forward only; drop the tables in a new migration.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE legal_document (
    document_type    text NOT NULL,
    document_version text NOT NULL,
    url              text NOT NULL,
    effective_from   date NOT NULL,
    CONSTRAINT legal_document_pkey PRIMARY KEY (document_type, document_version),
    CONSTRAINT legal_document_type_known CHECK (document_type IN ('TERMS', 'PRIVACY')),
    CONSTRAINT legal_document_version_format CHECK (document_version ~ '^[0-9]{4}-[0-9]{2}$')
);

INSERT INTO legal_document (document_type, document_version, url, effective_from) VALUES
('TERMS', '2026-11', '/legal/terms/2026-11', '2026-11-01'),
('PRIVACY', '2026-11', '/legal/privacy/2026-11', '2026-11-01');

CREATE TABLE customer (
    id            uuid        NOT NULL,
    status        text        NOT NULL DEFAULT 'PENDING_KYC',
    market_code   text,
    registered_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT customer_pkey PRIMARY KEY (id),
    CONSTRAINT customer_status_known
    CHECK (status IN ('PENDING_KYC', 'UNDER_REVIEW', 'ACTIVE', 'RESTRICTED', 'CLOSED')),
    CONSTRAINT customer_market_known CHECK (market_code IN ('ES', 'MX'))
);

CREATE TABLE customer_status_change (
    id          bigint      GENERATED ALWAYS AS IDENTITY,
    customer_id uuid        NOT NULL,
    from_status text        NOT NULL,
    to_status   text        NOT NULL,
    changed_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT customer_status_change_pkey PRIMARY KEY (id),
    CONSTRAINT customer_status_change_customer_fkey FOREIGN KEY (customer_id) REFERENCES customer (id)
);

-- Supports the foreign key to customer and a customer's history.
CREATE INDEX customer_status_change_customer ON customer_status_change (customer_id, changed_at);

CREATE TABLE personal_details (
    customer_id     uuid        NOT NULL,
    -- A customer edits their details a handful of times.
    -- squawk-ignore prefer-bigint-over-int
    details_version integer     NOT NULL,
    first_name      text        NOT NULL,
    last_name       text        NOT NULL,
    date_of_birth   date        NOT NULL,
    nationality     text        NOT NULL,
    tax_id          text        NOT NULL,
    address_line1   text        NOT NULL,
    address_line2   text,
    city            text        NOT NULL,
    postal_code     text        NOT NULL,
    region          text,
    country         text        NOT NULL,
    recorded_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT personal_details_pkey PRIMARY KEY (customer_id, details_version),
    CONSTRAINT personal_details_customer_fkey FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT personal_details_version_positive CHECK (details_version >= 1),
    CONSTRAINT personal_details_nationality_format CHECK (nationality ~ '^[A-Z]{2}$'),
    CONSTRAINT personal_details_country_format CHECK (country ~ '^[A-Z]{2}$'),
    CONSTRAINT personal_details_tax_id_format CHECK (tax_id ~ '^[A-Z0-9]{9,18}$')
);

CREATE TABLE identity_verification (
    id                  uuid        NOT NULL,
    customer_id         uuid        NOT NULL,
    provider_session_id text        NOT NULL,
    provider_url        text,
    started_at          timestamptz NOT NULL,
    CONSTRAINT identity_verification_pkey PRIMARY KEY (id),
    CONSTRAINT identity_verification_session_key UNIQUE (provider_session_id),
    CONSTRAINT identity_verification_customer_fkey FOREIGN KEY (customer_id) REFERENCES customer (id)
);

-- Supports the foreign key to customer and finding a customer's latest verification.
CREATE INDEX identity_verification_customer ON identity_verification (customer_id, started_at);

CREATE TABLE identity_verification_decision (
    verification_id uuid        NOT NULL,
    outcome         text        NOT NULL,
    reason          text,
    decided_at      timestamptz NOT NULL,
    CONSTRAINT identity_verification_decision_pkey PRIMARY KEY (verification_id),
    CONSTRAINT identity_verification_decision_verification_fkey FOREIGN KEY (verification_id)
    REFERENCES identity_verification (id),
    CONSTRAINT identity_verification_decision_outcome_known
    CHECK (outcome IN ('APPROVED', 'REJECTED', 'MANUAL_REVIEW'))
);

CREATE TABLE consent (
    customer_id      uuid        NOT NULL,
    document_type    text        NOT NULL,
    document_version text        NOT NULL,
    accepted_at      timestamptz NOT NULL,
    CONSTRAINT consent_pkey PRIMARY KEY (customer_id, document_type, document_version),
    CONSTRAINT consent_customer_fkey FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT consent_document_fkey FOREIGN KEY (document_type, document_version)
    REFERENCES legal_document (document_type, document_version)
);

-- Supports the foreign key to legal_document.
CREATE INDEX consent_document ON consent (document_type, document_version);

CREATE TABLE marketing_preference (
    customer_id    uuid        NOT NULL,
    -- A customer changes their mind a handful of times.
    -- squawk-ignore prefer-bigint-over-int
    choice_version integer     NOT NULL,
    opted_in       boolean     NOT NULL,
    recorded_at    timestamptz NOT NULL,
    CONSTRAINT marketing_preference_pkey PRIMARY KEY (customer_id, choice_version),
    CONSTRAINT marketing_preference_customer_fkey FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT marketing_preference_version_positive CHECK (choice_version >= 1)
);

COMMENT ON TABLE legal_document IS 'Versions of the legal documents customers accept; the current one of a type is the latest in effect.';
COMMENT ON COLUMN legal_document.document_type IS 'TERMS (terms and conditions) or PRIVACY (privacy policy).';
COMMENT ON COLUMN legal_document.document_version IS 'Version, as year and month, for example 2026-11.';
COMMENT ON COLUMN legal_document.url IS 'Where customers read it, relative to the front-end.';
COMMENT ON COLUMN legal_document.effective_from IS 'First day the version is in effect.';

COMMENT ON TABLE customer IS 'Customers, from their registration; the id is their Keycloak subject.';
COMMENT ON COLUMN customer.id IS 'The customer''s Keycloak subject, the customer_id claim of their tokens.';
COMMENT ON COLUMN customer.status IS 'PENDING_KYC, UNDER_REVIEW, ACTIVE, RESTRICTED or CLOSED, as the front-end''s contract defines them.';
COMMENT ON COLUMN customer.market_code IS 'ES or MX, from the country of their address; unknown until they give it.';
COMMENT ON COLUMN customer.registered_at IS 'When the customer first reached the bank''s back-end.';

COMMENT ON TABLE customer_status_change IS 'Every change of a customer''s status, for audit.';
COMMENT ON COLUMN customer_status_change.id IS 'Order of the change.';
COMMENT ON COLUMN customer_status_change.customer_id IS 'The customer.';
COMMENT ON COLUMN customer_status_change.from_status IS 'Status before.';
COMMENT ON COLUMN customer_status_change.to_status IS 'Status after.';
COMMENT ON COLUMN customer_status_change.changed_at IS 'When it changed.';

COMMENT ON TABLE personal_details IS 'Versions of a customer''s personal details; the latest is current. Append-only.';
COMMENT ON COLUMN personal_details.customer_id IS 'The customer.';
COMMENT ON COLUMN personal_details.details_version IS 'Version, from 1.';
COMMENT ON COLUMN personal_details.first_name IS 'First name.';
COMMENT ON COLUMN personal_details.last_name IS 'Last names.';
COMMENT ON COLUMN personal_details.date_of_birth IS 'Date of birth; customers are adults.';
COMMENT ON COLUMN personal_details.nationality IS 'Nationality, ISO 3166-1 alpha-2.';
COMMENT ON COLUMN personal_details.tax_id IS 'DNI or NIE in Spain, CURP in Mexico; upper case without spaces.';
COMMENT ON COLUMN personal_details.address_line1 IS 'Street and number.';
COMMENT ON COLUMN personal_details.address_line2 IS 'Rest of the address, if any.';
COMMENT ON COLUMN personal_details.city IS 'City.';
COMMENT ON COLUMN personal_details.postal_code IS 'Postal code.';
COMMENT ON COLUMN personal_details.region IS 'Province or state, if any.';
COMMENT ON COLUMN personal_details.country IS 'Country of the address, ISO 3166-1 alpha-2; it chooses the customer''s market.';
COMMENT ON COLUMN personal_details.recorded_at IS 'When this version was saved; verifications started before it do not count.';

COMMENT ON TABLE identity_verification IS 'Identity verifications started at the KYC provider. Append-only.';
COMMENT ON COLUMN identity_verification.id IS 'Identifier of the verification.';
COMMENT ON COLUMN identity_verification.customer_id IS 'The customer.';
COMMENT ON COLUMN identity_verification.provider_session_id IS 'The provider''s session; its decision names it.';
COMMENT ON COLUMN identity_verification.provider_url IS 'The provider''s capture page, if it hosts one.';
COMMENT ON COLUMN identity_verification.started_at IS 'When it was started.';

COMMENT ON TABLE identity_verification_decision IS 'The provider''s decision on a verification, at most one. Append-only.';
COMMENT ON COLUMN identity_verification_decision.verification_id IS 'The verification.';
COMMENT ON COLUMN identity_verification_decision.outcome IS 'APPROVED, REJECTED or MANUAL_REVIEW.';
COMMENT ON COLUMN identity_verification_decision.reason IS 'The provider''s reason, if given.';
COMMENT ON COLUMN identity_verification_decision.decided_at IS 'When the decision arrived.';

COMMENT ON TABLE consent IS 'Legal documents each customer accepted, by version. Append-only.';
COMMENT ON COLUMN consent.customer_id IS 'The customer.';
COMMENT ON COLUMN consent.document_type IS 'TERMS or PRIVACY.';
COMMENT ON COLUMN consent.document_version IS 'The version accepted.';
COMMENT ON COLUMN consent.accepted_at IS 'When it was accepted.';

COMMENT ON TABLE marketing_preference IS 'Versions of a customer''s marketing choice; the latest is current. Append-only.';
COMMENT ON COLUMN marketing_preference.customer_id IS 'The customer.';
COMMENT ON COLUMN marketing_preference.choice_version IS 'Version, from 1.';
COMMENT ON COLUMN marketing_preference.opted_in IS 'Whether they accept marketing.';
COMMENT ON COLUMN marketing_preference.recorded_at IS 'When they chose.';

-- The KYC file grows and is read; of a customer only the status and the market change.
GRANT SELECT ON legal_document TO customer_app;
GRANT SELECT, INSERT ON customer, customer_status_change, personal_details, identity_verification,
identity_verification_decision, consent, marketing_preference TO customer_app;
GRANT UPDATE (status, market_code) ON customer TO customer_app;
