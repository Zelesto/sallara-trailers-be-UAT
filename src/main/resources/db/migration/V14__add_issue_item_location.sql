ALTER TABLE driver_issue_items
    ADD COLUMN IF NOT EXISTS location_id BIGINT;

ALTER TABLE vehicle_issue_items
    ADD COLUMN IF NOT EXISTS location_id BIGINT;

UPDATE driver_issue_items issue_item
SET location_id = item.location_id
FROM inventory_item item
WHERE issue_item.item_id = item.id
  AND issue_item.location_id IS NULL
  AND item.location_id IS NOT NULL;

UPDATE vehicle_issue_items issue_item
SET location_id = item.location_id
FROM inventory_item item
WHERE issue_item.item_id = item.id
  AND issue_item.location_id IS NULL
  AND item.location_id IS NOT NULL;
