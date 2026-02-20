-- ─────────────────────────────────────────────────────────────────────────────
-- Schema for distributed property system (runs on BOTH db-us and db-eu)
-- ─────────────────────────────────────────────────────────────────────────────

CREATE TABLE IF NOT EXISTS properties (
    id              BIGINT       PRIMARY KEY,
    price           DECIMAL(15,2) NOT NULL,
    bedrooms        INTEGER,
    bathrooms       INTEGER,
    region_origin   VARCHAR(2)   NOT NULL,
    version         INTEGER      NOT NULL DEFAULT 1,
    updated_at      TIMESTAMP    NOT NULL DEFAULT NOW()
);

-- Idempotency store: track processed X-Request-IDs
CREATE TABLE IF NOT EXISTS idempotency_keys (
    request_id      VARCHAR(255) PRIMARY KEY,
    response_body   TEXT         NOT NULL,
    response_status INTEGER      NOT NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_properties_region ON properties(region_origin);
CREATE INDEX IF NOT EXISTS idx_properties_updated ON properties(updated_at);
