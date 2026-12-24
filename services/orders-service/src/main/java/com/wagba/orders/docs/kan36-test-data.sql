-- ===================== A) pretend the payment succeeded (replace ORDER_ID_HERE with the order id) =====================
UPDATE orders SET status = 'AwaitingRestaurantAcceptance', paid_at = now() WHERE id = 'ORDER_ID_HERE';

-- ===================== B) what was recorded =====================
SELECT event_type, aggregate_version AS v, payload->>'status' AS status, payload->>'previousStatus' AS previous,
    payload->>'reason' AS reason, payload->>'refundAmountMinor' AS refund, published_at
FROM outbox_messages WHERE event_type <> 'OrderCreated' ORDER BY occurred_at;

SELECT order_id, from_status, to_status, source, reason FROM order_status_history ORDER BY created_at;