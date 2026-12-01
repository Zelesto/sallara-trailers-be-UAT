CREATE TABLE inventory_quantity_history (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL,
    previous_quantity INTEGER,
    new_quantity INTEGER,
    previous_unit_cost NUMERIC(10, 2),
    new_unit_cost NUMERIC(10, 2),
    changed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    changed_by VARCHAR(100),
    change_source VARCHAR(50) NOT NULL
);

CREATE INDEX idx_inventory_quantity_history_item_changed
    ON inventory_quantity_history (item_id, changed_at DESC, id DESC);

INSERT INTO inventory_quantity_history (
    item_id, new_quantity, new_unit_cost, changed_at, change_source
)
SELECT id, quantity, unit_cost, CURRENT_TIMESTAMP, 'BASELINE'
FROM inventory_item;

CREATE FUNCTION record_inventory_quantity_history_on_insert()
RETURNS TRIGGER AS $$
BEGIN
    INSERT INTO inventory_quantity_history (
        item_id, new_quantity, new_unit_cost, changed_at, changed_by, change_source
    )
    VALUES (
        NEW.id, NEW.quantity, NEW.unit_cost, CURRENT_TIMESTAMP, CURRENT_USER, 'ITEM_CREATED'
    );
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER inventory_quantity_history_after_insert
AFTER INSERT ON inventory_item
FOR EACH ROW
EXECUTE FUNCTION record_inventory_quantity_history_on_insert();

CREATE FUNCTION record_inventory_quantity_history_on_update()
RETURNS TRIGGER AS $$
BEGIN
    INSERT INTO inventory_quantity_history (
        item_id, previous_quantity, new_quantity,
        previous_unit_cost, new_unit_cost,
        changed_at, changed_by, change_source
    )
    VALUES (
        NEW.id, OLD.quantity, NEW.quantity,
        OLD.unit_cost, NEW.unit_cost,
        CURRENT_TIMESTAMP, CURRENT_USER, 'ITEM_UPDATED'
    );
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER inventory_quantity_history_after_update
AFTER UPDATE OF quantity, unit_cost ON inventory_item
FOR EACH ROW
WHEN (OLD.quantity IS DISTINCT FROM NEW.quantity OR OLD.unit_cost IS DISTINCT FROM NEW.unit_cost)
EXECUTE FUNCTION record_inventory_quantity_history_on_update();
