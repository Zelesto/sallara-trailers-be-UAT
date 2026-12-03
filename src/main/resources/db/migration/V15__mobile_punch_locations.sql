CREATE TABLE IF NOT EXISTS mobile_punch_location (
    id BIGSERIAL PRIMARY KEY,
    timesheet_entry_id BIGINT NOT NULL REFERENCES timesheet_entries(id),
    punch_type VARCHAR(20) NOT NULL,
    occurred_at TIMESTAMP NOT NULL,
    latitude NUMERIC(10, 7) NOT NULL,
    longitude NUMERIC(10, 7) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_mobile_punch_location_entry
    ON mobile_punch_location(timesheet_entry_id);
