ALTER TABLE stock_movement
    ADD COLUMN IF NOT EXISTS location_id BIGINT;

ALTER TABLE stock_movement
    ADD COLUMN IF NOT EXISTS source_location_id BIGINT;

ALTER TABLE stock_movement
    ADD COLUMN IF NOT EXISTS destination_location_id BIGINT;

CREATE TABLE IF NOT EXISTS inventory_location_stock (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL REFERENCES inventory_item(id) ON DELETE CASCADE,
    location_id BIGINT NOT NULL REFERENCES inventory_location(id),
    quantity INTEGER NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    CONSTRAINT uk_inventory_location_stock_item_location UNIQUE (item_id, location_id)
);

CREATE INDEX IF NOT EXISTS idx_inventory_location_stock_location
    ON inventory_location_stock (location_id);

INSERT INTO inventory_location_stock (item_id, location_id, quantity)
SELECT id, location_id, GREATEST(COALESCE(quantity, 0), 0)
FROM inventory_item
WHERE location_id IS NOT NULL
ON CONFLICT (item_id, location_id) DO NOTHING;
