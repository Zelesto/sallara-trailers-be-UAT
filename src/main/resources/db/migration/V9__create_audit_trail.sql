CREATE TABLE IF NOT EXISTS audit_log (
    id BIGSERIAL PRIMARY KEY,
    audit_uuid VARCHAR(36) UNIQUE,
    user_id BIGINT,
    username VARCHAR(100),
    actor_name VARCHAR(201),
    user_role VARCHAR(50),
    ip_address VARCHAR(50),
    user_agent TEXT,
    session_id VARCHAR(100),
    action_type VARCHAR(50),
    module VARCHAR(50),
    entity_type VARCHAR(100),
    entity_id BIGINT,
    entity_reference VARCHAR(200),
    field_changes JSONB,
    old_value TEXT,
    new_value TEXT,
    request_data JSONB,
    response_status INTEGER,
    response_message TEXT,
    error_message TEXT,
    error_code INTEGER,
    stack_trace TEXT,
    http_method VARCHAR(10),
    endpoint VARCHAR(255),
    duration_ms INTEGER,
    created_at TIMESTAMP
);

ALTER TABLE audit_log ADD COLUMN IF NOT EXISTS actor_name VARCHAR(201);

UPDATE audit_log audit
SET actor_name = NULLIF(TRIM(CONCAT_WS(' ', app_user.first_name, app_user.last_name)), '')
FROM app_user
WHERE audit.user_id = app_user.id
  AND audit.actor_name IS NULL;

CREATE INDEX IF NOT EXISTS idx_audit_log_created_at ON audit_log (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_log_user_id ON audit_log (user_id);
