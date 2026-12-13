-- orders-service / orders_db : initial schema
--
-- Conventions
--  * ids are UUIDs, timestamps are TIMESTAMPTZ (UTC)
--  * money is BIGINT in minor units (15000 = 150.00); every amount sits next to its currency
--  * references to other services (customer_id, restaurant_id, catalog ids) are plain UUIDs, no foreign key
--  * orders are never deleted: they move through statuses and every move is kept in order_status_history
--  * prices, names and options are a SNAPSHOT of what the customer bought: later menu changes never touch them

-- Readable order number for customers. Gaps are normal (a rolled-back insert still uses a number).
CREATE SEQUENCE order_number_seq START WITH 100001 INCREMENT BY 1;

-- ---------------------------------------------------------------------
-- Orders
-- ---------------------------------------------------------------------
CREATE TABLE orders (
                        id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        order_number        BIGINT       NOT NULL DEFAULT nextval('order_number_seq'),
                        customer_id         UUID         NOT NULL,                  -- users-service reference
                        restaurant_id       UUID         NOT NULL,                  -- restaurant-portal reference
                        restaurant_name     VARCHAR(150) NOT NULL,                  -- snapshot
                        status              VARCHAR(40)  NOT NULL DEFAULT 'PendingPayment',
                        currency            CHAR(3)      NOT NULL,
                        subtotal_minor      BIGINT       NOT NULL,
                        delivery_fee_minor  BIGINT       NOT NULL DEFAULT 0,
                        total_minor         BIGINT       NOT NULL,
                        delivery_address    JSONB        NOT NULL,                  -- snapshot: recipient, phone, address, coordinates
                        customer_note       TEXT,
                        cancellation_reason TEXT,                                   -- also holds the restaurant's reason when it rejects
                        idempotency_key     VARCHAR(150) NOT NULL,                  -- from the Idempotency-Key header of POST /orders
                        request_hash        VARCHAR(64)  NOT NULL,                  -- SHA-256 of the request: same key + different body is a conflict
                        quoted_at           TIMESTAMPTZ  NOT NULL,                  -- when restaurant-portal priced the order
                        payment_expires_at  TIMESTAMPTZ  NOT NULL,                  -- an unpaid order is cancelled after this moment
                        paid_at             TIMESTAMPTZ,
                        version             INTEGER      NOT NULL DEFAULT 0,
                        created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
                        updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),

                        CONSTRAINT uq_orders_number      UNIQUE (order_number),
                        CONSTRAINT uq_orders_idempotency UNIQUE (customer_id, idempotency_key),
                        CONSTRAINT ck_orders_status CHECK (status IN (
                                                                      'PendingPayment', 'PaymentFailed', 'AwaitingRestaurantAcceptance', 'Rejected',
                                                                      'Accepted', 'Preparing', 'Ready', 'Completed', 'Cancelled')),
                        CONSTRAINT ck_orders_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_orders_amounts CHECK (
        subtotal_minor >= 0 AND delivery_fee_minor >= 0
        AND total_minor = subtotal_minor + delivery_fee_minor),
    CONSTRAINT ck_orders_address CHECK (jsonb_typeof(delivery_address) = 'object'),
    CONSTRAINT ck_orders_note CHECK (customer_note IS NULL OR char_length(customer_note) <= 500),
    CONSTRAINT ck_orders_key CHECK (char_length(btrim(idempotency_key)) > 0),
    -- an unpaid order has no payment time ...
    CONSTRAINT ck_orders_unpaid CHECK (status NOT IN ('PendingPayment', 'PaymentFailed') OR paid_at IS NULL),
    -- ... and an order the restaurant has seen (or rejected) was paid. Cancelled may be either.
    CONSTRAINT ck_orders_paid CHECK (
        status NOT IN ('AwaitingRestaurantAcceptance', 'Rejected', 'Accepted', 'Preparing', 'Ready', 'Completed')
        OR paid_at IS NOT NULL)
);
CREATE INDEX ix_orders_customer         ON orders (customer_id, created_at DESC);
CREATE INDEX ix_orders_restaurant       ON orders (restaurant_id, status, created_at DESC);
CREATE INDEX ix_orders_status           ON orders (status, created_at DESC);
CREATE INDEX ix_orders_payment_deadline ON orders (payment_expires_at) WHERE status = 'PendingPayment';

-- ---------------------------------------------------------------------
-- Order lines and their chosen options (snapshots from the price quote)
-- ---------------------------------------------------------------------
CREATE TABLE order_items (
                             id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                             order_id                 UUID         NOT NULL REFERENCES orders (id),
                             line_number              INTEGER      NOT NULL,             -- the order the lines were sent in
                             catalog_item_id          UUID         NOT NULL,             -- restaurant-portal reference
                             catalog_item_version     INTEGER,
                             item_name                VARCHAR(150) NOT NULL,             -- snapshot
                             quantity                 INTEGER      NOT NULL,
                             base_unit_price_minor    BIGINT       NOT NULL,
                             options_unit_total_minor BIGINT       NOT NULL DEFAULT 0,
                             line_total_minor         BIGINT       NOT NULL,
                             CONSTRAINT uq_order_items_line     UNIQUE (order_id, line_number),
                             CONSTRAINT ck_order_items_quantity CHECK (quantity BETWEEN 1 AND 99),
                             CONSTRAINT ck_order_items_prices   CHECK (base_unit_price_minor >= 0 AND options_unit_total_minor >= 0),
                             CONSTRAINT ck_order_items_total    CHECK (
                                 line_total_minor = quantity * (base_unit_price_minor + options_unit_total_minor))
);
CREATE INDEX ix_order_items_order ON order_items (order_id);

CREATE TABLE order_item_options (
                                    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                                    order_item_id     UUID         NOT NULL REFERENCES order_items (id),
                                    position          INTEGER      NOT NULL,                    -- menu order within the line
                                    catalog_group_id  UUID         NOT NULL,                    -- restaurant-portal references
                                    catalog_option_id UUID         NOT NULL,
                                    group_name        VARCHAR(100) NOT NULL,                    -- snapshot
                                    option_name       VARCHAR(100) NOT NULL,                    -- snapshot
                                    extra_price_minor BIGINT       NOT NULL DEFAULT 0,
                                    CONSTRAINT uq_item_options_position UNIQUE (order_item_id, position),
                                    CONSTRAINT uq_item_options_option   UNIQUE (order_item_id, catalog_option_id),
                                    CONSTRAINT ck_item_options_price    CHECK (extra_price_minor >= 0)
);

-- ---------------------------------------------------------------------
-- Timeline: one row per status change. This is also the audit trail of orders.
-- ---------------------------------------------------------------------
CREATE TABLE order_status_history (
                                      id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                                      order_id       UUID        NOT NULL REFERENCES orders (id),
                                      from_status    VARCHAR(40),                                 -- null for the first row
                                      to_status      VARCHAR(40) NOT NULL,
                                      source         VARCHAR(20) NOT NULL,                        -- who or what made the change
                                      actor_user_id  UUID,                                        -- null for Payment and System
                                      reason         TEXT,
                                      correlation_id UUID,
                                      created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
                                      CONSTRAINT ck_history_from CHECK (from_status IS NULL OR from_status IN (
                                                                                                               'PendingPayment', 'PaymentFailed', 'AwaitingRestaurantAcceptance', 'Rejected',
                                                                                                               'Accepted', 'Preparing', 'Ready', 'Completed', 'Cancelled')),
                                      CONSTRAINT ck_history_to CHECK (to_status IN (
                                                                                    'PendingPayment', 'PaymentFailed', 'AwaitingRestaurantAcceptance', 'Rejected',
                                                                                    'Accepted', 'Preparing', 'Ready', 'Completed', 'Cancelled')),
                                      CONSTRAINT ck_history_source CHECK (source IN ('Customer', 'Restaurant', 'Admin', 'Payment', 'System')),
                                      CONSTRAINT ck_history_move   CHECK (from_status IS NULL OR from_status <> to_status)
);
CREATE INDEX ix_history_order ON order_status_history (order_id, created_at);

-- ---------------------------------------------------------------------
-- Read model fed by restaurant-portal events. It only answers "who owns this restaurant?"
-- (and its name), for the restaurant dashboard. restaurant-portal stays the source of truth.
-- No foreign key from orders: this copy can lag a few seconds behind the events.
-- ---------------------------------------------------------------------
CREATE TABLE restaurant_directory (
                                      restaurant_id    UUID PRIMARY KEY,
                                      owner_user_id    UUID         NOT NULL,
                                      name             VARCHAR(150) NOT NULL,
                                      currency         CHAR(3)      NOT NULL,
                                      status           VARCHAR(20)  NOT NULL,
                                      accepting_orders BOOLEAN      NOT NULL DEFAULT TRUE,
                                      owner_suspended  BOOLEAN      NOT NULL DEFAULT FALSE,
                                      source_version   INTEGER      NOT NULL,                     -- an older event never overwrites a newer one
                                      updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
                                      CONSTRAINT ck_directory_status   CHECK (status IN ('Pending', 'Approved', 'Rejected', 'Suspended')),
                                      CONSTRAINT ck_directory_currency CHECK (currency ~ '^[A-Z]{3}$')
    );
CREATE INDEX ix_directory_owner ON restaurant_directory (owner_user_id);

-- ---------------------------------------------------------------------
-- Messaging
-- ---------------------------------------------------------------------
CREATE TABLE outbox_messages (
                                 id                UUID PRIMARY KEY,                         -- = eventId
                                 aggregate_type    VARCHAR(100) NOT NULL,
                                 aggregate_id      UUID         NOT NULL,
                                 aggregate_version INTEGER      NOT NULL,
                                 event_type        VARCHAR(150) NOT NULL,
                                 event_version     INTEGER      NOT NULL DEFAULT 1,
                                 correlation_id    UUID,
                                 payload           JSONB        NOT NULL,
                                 occurred_at       TIMESTAMPTZ  NOT NULL,
                                 published_at      TIMESTAMPTZ,
                                 attempt_count     INTEGER      NOT NULL DEFAULT 0,
                                 next_attempt_at   TIMESTAMPTZ
);
CREATE INDEX ix_outbox_unpublished ON outbox_messages (next_attempt_at) WHERE published_at IS NULL;

-- Idempotent consumers: an event that was already handled is skipped
CREATE TABLE processed_messages (
                                    consumer_name VARCHAR(150) NOT NULL,
                                    event_id      UUID         NOT NULL,
                                    processed_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
                                    PRIMARY KEY (consumer_name, event_id)
);