ALTER TABLE incidents ALTER COLUMN trip_id DROP NOT NULL;

ALTER TABLE incidents ADD COLUMN driver_id BIGINT;
ALTER TABLE incidents ADD COLUMN vehicle_id BIGINT;

ALTER TABLE incidents
    ADD CONSTRAINT fk_incidents_driver
        FOREIGN KEY (driver_id) REFERENCES driver (id);

ALTER TABLE incidents
    ADD CONSTRAINT fk_incidents_vehicle
        FOREIGN KEY (vehicle_id) REFERENCES vehicle (id);

CREATE INDEX idx_incidents_driver_reported_at
    ON incidents (driver_id, reported_at DESC);

CREATE INDEX idx_incidents_vehicle_reported_at
    ON incidents (vehicle_id, reported_at DESC);
