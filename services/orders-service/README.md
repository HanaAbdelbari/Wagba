# orders-service

The whole life of an order: creation from a server-side price quote, customer views and cancellation, restaurant handling, and payment results.

- Port: 5004
- Database: `orders_db` (PostgreSQL)

## Events published
Every event is written to the `outbox_messages` table in the same transaction as the change, and a background publisher sends it to the topic exchange `wagba.events` and waits for the broker's confirmation. If RabbitMQ is down the order flow keeps working and the events are sent when it is back (retry delay 2s, 4s ... up to about 5 minutes). Published events are deleted after 7 days.

Every message has the same envelope:

| Field | Meaning |
|---|---|
| `eventId` | unique id of the event: consumers use it to ignore duplicates |
| `eventType` | for example `OrderCreated` |
| `version` | version of the event format |
| `occurredAt` | when it happened (UTC) |
| `correlationId` | id of the HTTP request that caused it, to trace one order across services |
| `aggregateType`, `aggregateId` | always `Order` and the order id |
| `aggregateVersion` | the version of the order after the change: a consumer ignores an event older than what it already knows |
| `payload` | the details (no phone number and no address) |


| Event | Routing key | When | Status |
|---|---|---|---|
| OrderCreated | `order.created` | an order was placed | done |
| OrderCancelled | `order.cancelled` | the customer cancelled (payload has `paid` and `refundAmountMinor`, so Payments can refund) | done |
| OrderConfirmed | `order.confirmed` | payment succeeded and the order goes to the restaurant | KAN-38 |
| OrderAccepted | `order.accepted` | the restaurant accepted | KAN-36 |
| OrderRejected | `order.rejected` | the restaurant rejected (payload has `paid` and `refundAmountMinor`) | KAN-36 |
| OrderPreparing | `order.preparing` | preparation started | KAN-36 |
| OrderReady | `order.ready` | ready for delivery | KAN-36 |
| OrderCompleted | `order.completed` | delivered | KAN-36 |
| OrderConfirmed | `order.confirmed` | payment succeeded and the order goes to the restaurant | done |
| OrderPaymentFailed | `order.payment.failed` | the payment failed: the customer may retry or cancel | done |
| OrderRefundRequested | `order.refund.requested` | money was collected that the order cannot keep (the payment arrived after the cancellation, the amount did not match, or the order is unknown). The order itself is NOT changed. Payload: `orderId`, `paymentId`, `amountMinor`, `currency`, `reason` | done |

A consumer that wants every order event binds its queue to `order.#`.

## Configuration
| Property | Meaning |
|---|---|
| `wagba.events.exchange` | name of the topic exchange (default `wagba.events`) |
| `wagba.outbox.publisher-enabled` | switch the publisher and the cleanup off (the integration tests do) |
| `wagba.outbox.poll-interval-ms`, `wagba.outbox.batch-size` | how often and how many events are sent per round |
| `wagba.outbox.retention-days` | how long published events are kept |

## Restaurant dashboard (RestaurantUser, own restaurants only)
| Endpoint | What it does |
|---|---|
| `GET /restaurants/{restaurantId}/orders` | the PAID orders of the restaurant (filter `status`, pagination) |
| `GET /restaurant/orders/{id}` | one order with its lines and the delivery address |
| `POST /restaurant/orders/{id}/accept` | AwaitingRestaurantAcceptance to Accepted (not allowed while the restaurant is suspended) |
| `POST /restaurant/orders/{id}/reject` | AwaitingRestaurantAcceptance to Rejected, body `{ "reason": "..." }` is required, the event asks Payments for a refund |
| `POST /restaurant/orders/{id}/start-preparation` | Accepted to Preparing |
| `POST /restaurant/orders/{id}/mark-ready` | Preparing to Ready |
| `POST /restaurant/orders/{id}/complete` | Ready to Completed |

A restaurant never sees an order that was not paid. Repeating an action answers 200 and changes nothing. An action out of order, or on an order the customer cancelled, answers 409.

## Payment timeout
An order must be paid within `wagba.orders.payment-window-minutes` (15 by default). A background job runs every minute and cancels every `PendingPayment` order whose payment deadline has passed:

- the order becomes `Cancelled` with the reason "Payment window expired", the timeline row has source `System` (no user), and an `OrderCancelled` event is published (`cancelledBy = System`, `paid = false`, `refundAmountMinor = 0`)
- every order is handled in its own transaction and its row is locked first, then checked again: a payment result or a customer cancellation arriving at the same moment cannot both win
- an order that was paid, an order whose payment failed, and an order that is already cancelled are never touched
- a payment that arrives after the cancellation does not reopen the order: it produces an `OrderRefundRequested` event (see "Events consumed")

| Property | Meaning |
|---|---|
| `wagba.payment-timeout.enabled` | switch the job off (the integration tests do) |
| `wagba.payment-timeout.interval-ms` | time between runs, 60000 by default |
| `wagba.payment-timeout.initial-delay-ms` | wait after startup before the first run, 30000 by default |
| `wagba.payment-timeout.batch-size` | orders handled per round, 100 by default. A full round that made progress is followed by another one, up to 10 rounds per run |