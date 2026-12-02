-- Migration:   V0001__create_inbound_transfer.sql
-- Service:     payment-service (database payment, schema payment)
-- Purpose:     Keep the receipt of every credit transfer that arrives from a rail: credited, with the account
--              and the ledger transaction, or rejected, with its ISO 20022 reason; once per message.
-- Objects:     + table inbound_transfer, grants to payment_app
-- Normal form: BCNF. Key (scheme, message_id) -> every other column. The message's currency is stored as
--              received, not derived from the scheme: a message in another currency is rejected (AM03) and its
--              receipt must say what arrived. account_ref and ledger_transaction_id are references to other
--              services, without foreign keys (each service has its own database).
-- Invariants:  one receipt per scheme and message (primary key); a receipt is ACCEPTED with an account and a
--              ledger transaction, or REJECTED with a reason of the form AC01 (CHECK); an accepted amount is
--              positive (CHECK); a ledger transaction credits one message (unique key). Receipts are never
--              changed or deleted: payment_app may only SELECT and INSERT.
-- Locks:       none (first migration).
-- Phase:       expand.
-- Compatible with the previous application version: yes (first migration).
-- Rollback:    forward only; drop the table in a new migration.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE inbound_transfer (
    scheme                 text        NOT NULL,
    message_id             text        NOT NULL,
    creditor_identifier    text        NOT NULL,
    amount_minor           bigint      NOT NULL,
    currency_code          text        NOT NULL,
    debtor_name            text        NOT NULL,
    debtor_identifier      text,
    remittance_information text,
    received_at            timestamptz NOT NULL,
    status                 text        NOT NULL,
    reason_code            text,
    account_ref            uuid,
    ledger_transaction_id  uuid,
    CONSTRAINT inbound_transfer_pkey PRIMARY KEY (scheme, message_id),
    CONSTRAINT inbound_transfer_ledger_transaction_key UNIQUE (ledger_transaction_id),
    CONSTRAINT inbound_transfer_scheme_known CHECK (scheme IN ('SEPA', 'SPEI')),
    CONSTRAINT inbound_transfer_message_id_length CHECK (length(message_id) BETWEEN 1 AND 35),
    CONSTRAINT inbound_transfer_currency_format CHECK (currency_code ~ '^[A-Z]{3}$'),
    CONSTRAINT inbound_transfer_status_known CHECK (status IN ('ACCEPTED', 'REJECTED')),
    CONSTRAINT inbound_transfer_reason_format CHECK (reason_code ~ '^[A-Z]{2}[0-9]{2}$'),
    CONSTRAINT inbound_transfer_rejected_iff_reason CHECK ((status = 'REJECTED') = (reason_code IS NOT NULL)),
    CONSTRAINT inbound_transfer_accepted_iff_account CHECK ((status = 'ACCEPTED') = (account_ref IS NOT NULL)),
    CONSTRAINT inbound_transfer_accepted_iff_ledger
    CHECK ((status = 'ACCEPTED') = (ledger_transaction_id IS NOT NULL)),
    CONSTRAINT inbound_transfer_accepted_amount_positive CHECK (status = 'REJECTED' OR amount_minor > 0)
);

COMMENT ON TABLE inbound_transfer IS 'Receipts of credit transfers that arrived from a rail, one per message; never changed.';
COMMENT ON COLUMN inbound_transfer.scheme IS 'The rail: SEPA (euros, IBANs) or SPEI (pesos, CLABEs).';
COMMENT ON COLUMN inbound_transfer.message_id IS 'The rail''s identifier of the message (ISO 20022 Max35Text); retries repeat it.';
COMMENT ON COLUMN inbound_transfer.creditor_identifier IS 'The beneficiary''s account number as received, without spaces.';
COMMENT ON COLUMN inbound_transfer.amount_minor IS 'Amount as received, in minor units of currency_code.';
COMMENT ON COLUMN inbound_transfer.currency_code IS 'Currency as received; it must be the scheme''s to be credited.';
COMMENT ON COLUMN inbound_transfer.debtor_name IS 'Who sent the money.';
COMMENT ON COLUMN inbound_transfer.debtor_identifier IS 'The sender''s account number, if given.';
COMMENT ON COLUMN inbound_transfer.remittance_information IS 'What the payment is for, if given (Max140Text).';
COMMENT ON COLUMN inbound_transfer.received_at IS 'When the message was decided.';
COMMENT ON COLUMN inbound_transfer.status IS 'ACCEPTED (credited) or REJECTED.';
COMMENT ON COLUMN inbound_transfer.reason_code IS 'ISO 20022 external status reason of a rejection: AC01, AC04, AM03 or AM12.';
COMMENT ON COLUMN inbound_transfer.account_ref IS 'The credited account (account-service''s identifier).';
COMMENT ON COLUMN inbound_transfer.ledger_transaction_id IS 'The ledger transaction that credited the account.';

-- Receipts are kept and read; nothing changes them.
GRANT SELECT, INSERT ON inbound_transfer TO payment_app;
