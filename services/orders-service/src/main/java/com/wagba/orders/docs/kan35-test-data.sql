-- ===================== A) the restaurant accepted it (replace ORDER_ID_HERE with oid2) =====================
UPDATE orders SET status = 'Accepted', paid_at = now() WHERE id = 'ORDER_ID_HERE';

-- ===================== B) it was paid, the restaurant has not answered yet (oid3) =====================
UPDATE orders SET status = 'AwaitingRestaurantAcceptance', paid_at = now() WHERE id = 'ORDER_ID_HERE';

-- ===================== C) what was recorded =====================
SELECT aggregate_version AS v, payload->>'previousStatus' AS previous, payload->>'paid' AS paid,
    payload->>'refundAmountMinor' AS refund, payload->>'reason' AS reason, published_at
FROM outbox_messages WHERE event_type = 'OrderCancelled' ORDER BY occurred_at;

SELECT order_id, from_status, to_status, source, reason
FROM order_status_history WHERE to_status = 'Cancelled' ORDER BY created_at;