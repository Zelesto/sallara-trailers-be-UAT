ALTER TABLE driver
    ADD COLUMN IF NOT EXISTS national_id_number VARCHAR(50);

CREATE UNIQUE INDEX IF NOT EXISTS idx_driver_national_id_number
    ON driver (national_id_number)
    WHERE national_id_number IS NOT NULL AND national_id_number <> '';
