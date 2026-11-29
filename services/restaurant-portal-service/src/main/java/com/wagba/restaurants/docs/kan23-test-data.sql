-- ===================== A) suspend Option Test R1 =====================
UPDATE restaurants SET status = 'Suspended' WHERE name = 'Option Test R1';

-- ===================== B) restore =====================
UPDATE restaurants SET status = 'Approved' WHERE name = 'Option Test R1';
------------------------------------------------------------------------
-- the option structure as stored (archived rows included)
SELECT i.name AS item, g.name AS grp, g.min_selections AS min, g.max_selections AS max,
       g.is_active AS grp_active, o.name AS option, o.extra_price_minor AS extra, o.is_active AS opt_active
FROM menu_items i
    JOIN option_groups g ON g.item_id = i.id
    LEFT JOIN options o ON o.group_id = g.id
WHERE i.restaurant_id = (SELECT id FROM restaurants WHERE name = 'Option Test R1' ORDER BY created_at DESC LIMIT 1)
ORDER BY i.name, g.sort_order, g.name, o.sort_order;

-- every options change bumps the item's version
SELECT name, version, is_active FROM menu_items WHERE name IN ('Margherita', 'Pepperoni') ORDER BY name;

-- audit trail
SELECT created_at, action, entity_type, changes
FROM audit_logs
WHERE entity_type IN ('OptionGroup', 'Option')
ORDER BY created_at;

-- one snapshot event per real change, waiting for the publisher (KAN-25)
SELECT occurred_at, aggregate_version AS version, jsonb_array_length(payload->'groups') AS groups, published_at
FROM outbox_messages
WHERE event_type = 'ItemOptionsChanged'
ORDER BY occurred_at;

-- the full snapshot of the latest event
SELECT jsonb_pretty(payload) FROM outbox_messages
WHERE event_type = 'ItemOptionsChanged' ORDER BY occurred_at DESC LIMIT 1;