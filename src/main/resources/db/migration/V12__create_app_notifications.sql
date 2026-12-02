CREATE TABLE IF NOT EXISTS app_notification (
    id BIGSERIAL PRIMARY KEY,
    recipient_id BIGINT NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    title VARCHAR(120) NOT NULL,
    message VARCHAR(500) NOT NULL,
    notification_type VARCHAR(40) NOT NULL,
    entity_type VARCHAR(40),
    entity_id BIGINT,
    target_path VARCHAR(255),
    read_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_app_notification_recipient_created
    ON app_notification (recipient_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_app_notification_recipient_read
    ON app_notification (recipient_id, read_at);

ALTER TABLE driver_money_requests
    ADD COLUMN IF NOT EXISTS decision_by BIGINT REFERENCES app_user(id);

ALTER TABLE driver_money_requests
    ADD COLUMN IF NOT EXISTS decided_at TIMESTAMP;
