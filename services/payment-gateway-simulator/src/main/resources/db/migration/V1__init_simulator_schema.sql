-- payment-gateway-simulator / gateway_simulator_db : initial schema
--
-- Conventions
--  * ids are UUIDs, timestamps are TIMESTAMPTZ (UTC)
--  * money is BIGINT in minor units (15000 = 150.00); every amount sits next to its currency
--  * secrets are never stored in clear text: the API key as a SHA-256 hash, the webhook secret encrypted
--  * rows are never deleted: everything keeps a status, and every webhook try is kept as a row
--  * the database refuses states that cannot exist (a succeeded payment without a finish time, a refund
--    of another merchant's payment, an event that is pending but has no time to be sent)

-- ---------------------------------------------------------------------
-- Merchants
-- ---------------------------------------------------------------------
CREATE TABLE merchants (
                           id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                           name                     VARCHAR(150) NOT NULL,
                           api_key_hash             VARCHAR(64)  NOT NULL,                 -- SHA-256 of the key, lowercase hex
                           webhook_url              TEXT         NOT NULL,
                           webhook_secret_encrypted TEXT         NOT NULL,                 -- it must be readable again to sign webhooks
                           is_active                BOOLEAN      NOT NULL DEFAULT TRUE,
                           created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
                           updated_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
                           CONSTRAINT uq_merchants_api_key  UNIQUE (api_key_hash),
                           CONSTRAINT ck_merchants_name     CHECK (char_length(btrim(name)) > 0),
                           CONSTRAINT ck_merchants_key_hash CHECK (api_key_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_merchants_url      CHECK (webhook_url ~ '^https?://[^/[:space:]]+'),
    CONSTRAINT ck_merchants_secret   CHECK (char_length(webhook_secret_encrypted) > 0)
);

-- ---------------------------------------------------------------------
-- Payment intents
-- ---------------------------------------------------------------------
CREATE TABLE payment_intents (
                                 id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                                 merchant_id        UUID         NOT NULL REFERENCES merchants (id),
                                 merchant_reference VARCHAR(150) NOT NULL,                        -- what the merchant calls it (Payments sends its attempt id)
                                 idempotency_key    VARCHAR(150) NOT NULL,
                                 request_hash       VARCHAR(64)  NOT NULL,                        -- SHA-256 of the request: same key + different body is a conflict
                                 amount_minor       BIGINT       NOT NULL,
                                 currency           CHAR(3)      NOT NULL,
                                 status             VARCHAR(30)  NOT NULL DEFAULT 'RequiresProcessing',
                                 scenario           VARCHAR(30)  NOT NULL,                        -- what this payment will do
                                 resolve_at         TIMESTAMPTZ,                                  -- when the job finishes it
                                 resolved_at        TIMESTAMPTZ,                                  -- when it reached its final status
                                 failure_code       VARCHAR(100),
                                 failure_message    VARCHAR(300),
                                 refunded_minor     BIGINT       NOT NULL DEFAULT 0,              -- sum of the refunds that are Pending or Succeeded
                                 metadata           JSONB,
                                 version            INTEGER      NOT NULL DEFAULT 0,
                                 created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
                                 updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),

                                 CONSTRAINT uq_intents_idempotency UNIQUE (merchant_id, idempotency_key),
                                 CONSTRAINT uq_intents_id_merchant UNIQUE (id, merchant_id),      -- the target of the composite foreign keys below
                                 CONSTRAINT ck_intents_status CHECK (status IN
                                                                     ('RequiresProcessing', 'Processing', 'Succeeded', 'Failed', 'TimedOut')),
                                 CONSTRAINT ck_intents_scenario CHECK (scenario IN
                                                                       ('Success', 'Decline', 'Delayed', 'Timeout', 'NeverResolves', 'DuplicateWebhook', 'LateWebhook')),
                                 CONSTRAINT ck_intents_amount    CHECK (amount_minor BETWEEN 1 AND 1000000000),
                                 CONSTRAINT ck_intents_currency  CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_intents_reference CHECK (char_length(btrim(merchant_reference)) > 0),
    CONSTRAINT ck_intents_key       CHECK (char_length(btrim(idempotency_key)) > 0),
    CONSTRAINT ck_intents_hash      CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_intents_metadata  CHECK (metadata IS NULL OR jsonb_typeof(metadata) = 'object'),
    -- a final status always has its finish time, and an unfinished payment never has one
    CONSTRAINT ck_intents_resolved CHECK ((status IN ('Succeeded', 'Failed', 'TimedOut')) = (resolved_at IS NOT NULL)),
    -- a failure reason only exists when the payment did not succeed
    CONSTRAINT ck_intents_failure CHECK (
        (failure_code IS NULL AND failure_message IS NULL) OR status IN ('Failed', 'TimedOut')),
    -- a payment that is being processed has a time to be finished, unless a developer will finish it by hand
    CONSTRAINT ck_intents_resolve_at CHECK (
        status <> 'Processing' OR scenario = 'NeverResolves' OR resolve_at IS NOT NULL),
    -- never refund more than was paid, and only a payment that succeeded can have refunds
    CONSTRAINT ck_intents_refunded CHECK (
        refunded_minor >= 0 AND refunded_minor <= amount_minor AND (refunded_minor = 0 OR status = 'Succeeded'))
);
CREATE INDEX ix_intents_merchant  ON payment_intents (merchant_id, created_at DESC);
CREATE INDEX ix_intents_reference ON payment_intents (merchant_id, merchant_reference);
CREATE INDEX ix_intents_due       ON payment_intents (resolve_at) WHERE status = 'Processing';

-- ---------------------------------------------------------------------
-- Refunds
-- ---------------------------------------------------------------------
CREATE TABLE refunds (
                         id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                         merchant_id       UUID         NOT NULL,
                         payment_intent_id UUID         NOT NULL,
                         idempotency_key   VARCHAR(150) NOT NULL,
                         request_hash      VARCHAR(64)  NOT NULL,
                         amount_minor      BIGINT       NOT NULL,
                         reason            VARCHAR(300),
                         status            VARCHAR(20)  NOT NULL DEFAULT 'Pending',
                         scenario          VARCHAR(30)  NOT NULL,
                         resolve_at        TIMESTAMPTZ,
                         resolved_at       TIMESTAMPTZ,
                         failure_code      VARCHAR(100),
                         failure_message   VARCHAR(300),
                         version           INTEGER      NOT NULL DEFAULT 0,
                         created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
                         updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),

                         CONSTRAINT uq_refunds_idempotency UNIQUE (merchant_id, idempotency_key),
                         CONSTRAINT uq_refunds_id_intent   UNIQUE (id, payment_intent_id), -- the target of the foreign key of webhook_events
    -- the payment must belong to the SAME merchant: a merchant cannot refund somebody else's payment
                         CONSTRAINT fk_refunds_intent FOREIGN KEY (payment_intent_id, merchant_id)
                             REFERENCES payment_intents (id, merchant_id),
                         CONSTRAINT ck_refunds_status   CHECK (status IN ('Pending', 'Succeeded', 'Failed')),
                         CONSTRAINT ck_refunds_scenario CHECK (scenario IN ('Success', 'Failure', 'Delayed')),
                         CONSTRAINT ck_refunds_amount   CHECK (amount_minor BETWEEN 1 AND 1000000000),
                         CONSTRAINT ck_refunds_key      CHECK (char_length(btrim(idempotency_key)) > 0),
                         CONSTRAINT ck_refunds_hash     CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_refunds_resolved CHECK ((status IN ('Succeeded', 'Failed')) = (resolved_at IS NOT NULL)),
    CONSTRAINT ck_refunds_failure  CHECK (
        (failure_code IS NULL AND failure_message IS NULL) OR status = 'Failed'),
    CONSTRAINT ck_refunds_resolve_at CHECK (
        status <> 'Pending' OR scenario <> 'Delayed' OR resolve_at IS NOT NULL)
);
CREATE INDEX ix_refunds_intent ON refunds (payment_intent_id);
CREATE INDEX ix_refunds_due    ON refunds (resolve_at) WHERE status = 'Pending';

-- ---------------------------------------------------------------------
-- Webhook notifications: ONE row per notification, however many times it is sent
-- ---------------------------------------------------------------------
CREATE TABLE webhook_events (
                                id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),   -- the event id the merchant sees, the same on every try
                                merchant_id          UUID         NOT NULL REFERENCES merchants (id),
                                event_type           VARCHAR(100) NOT NULL,
                                payment_intent_id    UUID         NOT NULL,
                                refund_id            UUID,                                          -- only for refund.* events
                                payload              JSONB        NOT NULL,                         -- the body that is signed and sent
                                status               VARCHAR(20)  NOT NULL DEFAULT 'Pending',
                                deliveries_wanted    SMALLINT     NOT NULL DEFAULT 1,               -- 2 for the duplicate scenario, +1 for every replay
                                deliveries_succeeded SMALLINT     NOT NULL DEFAULT 0,
                                attempt_count        INTEGER      NOT NULL DEFAULT 0,
                                next_attempt_at      TIMESTAMPTZ,                                   -- when to try next, the first time included
                                delivered_at         TIMESTAMPTZ,                                   -- the last successful delivery
                                created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),

    -- the payment (and the refund, if any) must belong to the merchant the event is for
                                CONSTRAINT fk_events_intent FOREIGN KEY (payment_intent_id, merchant_id)
                                    REFERENCES payment_intents (id, merchant_id),
                                CONSTRAINT fk_events_refund FOREIGN KEY (refund_id, payment_intent_id)
                                    REFERENCES refunds (id, payment_intent_id),
                                CONSTRAINT ck_events_type CHECK (event_type IN (
                                                                                'payment_intent.succeeded', 'payment_intent.failed', 'payment_intent.timed_out',
                                                                                'refund.succeeded', 'refund.failed')),
                                CONSTRAINT ck_events_refund  CHECK ((event_type LIKE 'refund.%') = (refund_id IS NOT NULL)),
                                CONSTRAINT ck_events_payload CHECK (jsonb_typeof(payload) = 'object'),
                                CONSTRAINT ck_events_status  CHECK (status IN ('Pending', 'Delivered', 'Failed')),
                                CONSTRAINT ck_events_counts  CHECK (
                                    deliveries_wanted BETWEEN 1 AND 5 AND deliveries_succeeded BETWEEN 0 AND deliveries_wanted
                                        AND attempt_count >= deliveries_succeeded),
    -- waiting events always have a time to be sent, finished ones never do: the job cannot forget one
                                CONSTRAINT ck_events_next CHECK ((status = 'Pending') = (next_attempt_at IS NOT NULL)),
                                CONSTRAINT ck_events_delivered CHECK (
                                    status <> 'Delivered' OR (delivered_at IS NOT NULL AND deliveries_succeeded = deliveries_wanted))
);
-- the job running twice must not create a second notification for the same payment or refund
CREATE UNIQUE INDEX ux_events_payment ON webhook_events (payment_intent_id, event_type) WHERE refund_id IS NULL;
CREATE UNIQUE INDEX ux_events_refund  ON webhook_events (refund_id, event_type)         WHERE refund_id IS NOT NULL;
CREATE INDEX ix_events_due      ON webhook_events (next_attempt_at) WHERE status = 'Pending';
CREATE INDEX ix_events_intent   ON webhook_events (payment_intent_id, created_at);
CREATE INDEX ix_events_merchant ON webhook_events (merchant_id, created_at DESC);

-- ---------------------------------------------------------------------
-- One row for every try to send an event
-- ---------------------------------------------------------------------
CREATE TABLE webhook_delivery_attempts (
                                           id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                                           event_id       UUID         NOT NULL REFERENCES webhook_events (id),
                                           attempt_number INTEGER      NOT NULL,
                                           http_status    INTEGER,                                     -- null when nobody answered (connection refused, timeout)
                                           error_message  VARCHAR(500),
                                           duration_ms    INTEGER,
                                           succeeded      BOOLEAN      NOT NULL,
                                           attempted_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
                                           CONSTRAINT uq_attempts_number   UNIQUE (event_id, attempt_number),
                                           CONSTRAINT ck_attempts_number   CHECK (attempt_number >= 1),
                                           CONSTRAINT ck_attempts_http     CHECK (http_status IS NULL OR http_status BETWEEN 100 AND 599),
                                           CONSTRAINT ck_attempts_duration CHECK (duration_ms IS NULL OR duration_ms >= 0),
    -- every try records what happened: an answer, or the reason there was none
                                           CONSTRAINT ck_attempts_outcome  CHECK (http_status IS NOT NULL OR error_message IS NOT NULL),
    -- only a 2xx answer is a success
                                           CONSTRAINT ck_attempts_success  CHECK (succeeded = (http_status IS NOT NULL AND http_status BETWEEN 200 AND 299))
);