CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE workspaces (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name                 VARCHAR(120) NOT NULL,
    is_demo              BOOLEAN NOT NULL DEFAULT FALSE,
    daily_scan_limit     INT NOT NULL DEFAULT 50,
    daily_llm_call_limit INT NOT NULL DEFAULT 100,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id  UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name     VARCHAR(120) NOT NULL,
    role          VARCHAR(10) NOT NULL CHECK (role IN ('ADMIN', 'VIEWER')),
    failed_logins INT NOT NULL DEFAULT 0,
    locked_until  TIMESTAMPTZ,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX uq_users_email ON users (LOWER(email));
CREATE INDEX idx_users_workspace ON users (workspace_id);

CREATE TABLE sessions (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash          CHAR(64) NOT NULL UNIQUE,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_seen_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at          TIMESTAMPTZ NOT NULL,
    absolute_expires_at TIMESTAMPTZ NOT NULL,
    ip                  VARCHAR(45),
    user_agent          VARCHAR(200)
);
CREATE INDEX idx_sessions_user ON sessions (user_id);

CREATE TABLE competitors (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    name         VARCHAR(150) NOT NULL,
    domain       VARCHAR(255) NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (workspace_id, domain)
);
CREATE INDEX idx_competitors_workspace ON competitors (workspace_id);

CREATE TABLE monitored_urls (
    id                     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    competitor_id          UUID NOT NULL REFERENCES competitors(id) ON DELETE CASCADE,
    workspace_id           UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    url                    TEXT NOT NULL CHECK (length(url) <= 2048),
    page_type              VARCHAR(20) NOT NULL DEFAULT 'PRICING' CHECK (page_type IN ('PRICING')),
    scan_frequency         VARCHAR(20) NOT NULL CHECK (scan_frequency IN ('DAILY', 'WEEKLY', 'ON_DEMAND')),
    is_active              BOOLEAN NOT NULL DEFAULT TRUE,
    status                 VARCHAR(30) NOT NULL DEFAULT 'PENDING'
                           CHECK (status IN ('PENDING', 'QUEUED', 'SUCCESS', 'UNCHANGED', 'BLOCKED_BY_WAF',
                                             'DISALLOWED_BY_ROBOTS', 'FETCH_FAILED', 'EXTRACTION_FAILED', 'NEEDS_REVIEW')),
    last_content_hash      CHAR(64),
    dismissed_content_hash CHAR(64),
    last_cleaned_markdown  TEXT,
    baseline_snapshot_id   UUID,
    latest_snapshot_id     UUID,
    last_error_code        VARCHAR(40),
    consecutive_failures   INT NOT NULL DEFAULT 0,
    last_crawled_at        TIMESTAMPTZ,
    next_scan_at           TIMESTAMPTZ,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (competitor_id, url)
);
CREATE INDEX idx_urls_competitor ON monitored_urls (competitor_id);
CREATE INDEX idx_urls_workspace ON monitored_urls (workspace_id);
CREATE INDEX idx_urls_due ON monitored_urls (next_scan_at)
    WHERE is_active AND scan_frequency IN ('DAILY', 'WEEKLY');

CREATE TABLE crawl_snapshots (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    monitored_url_id    UUID NOT NULL REFERENCES monitored_urls(id) ON DELETE CASCADE,
    workspace_id        UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    content_hash        CHAR(64) NOT NULL,
    extracted_data      JSONB NOT NULL,
    extraction_method   VARCHAR(30) NOT NULL,
    model_name          VARCHAR(60),
    prompt_tokens       INT NOT NULL DEFAULT 0,
    completion_tokens   INT NOT NULL DEFAULT 0,
    source_truncated    BOOLEAN NOT NULL DEFAULT FALSE,
    injection_suspected BOOLEAN NOT NULL DEFAULT FALSE,
    crawled_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_snapshots_url_time ON crawl_snapshots (monitored_url_id, crawled_at DESC);

ALTER TABLE monitored_urls
    ADD CONSTRAINT fk_urls_baseline FOREIGN KEY (baseline_snapshot_id)
        REFERENCES crawl_snapshots(id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_urls_latest FOREIGN KEY (latest_snapshot_id)
        REFERENCES crawl_snapshots(id) ON DELETE SET NULL;

-- One row per tier each time a snapshot becomes the baseline. Powers matrix and trends.
CREATE TABLE price_points (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    snapshot_id          UUID NOT NULL REFERENCES crawl_snapshots(id) ON DELETE CASCADE,
    monitored_url_id     UUID NOT NULL REFERENCES monitored_urls(id) ON DELETE CASCADE,
    workspace_id         UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    tier_key             VARCHAR(120) NOT NULL,
    tier_name            VARCHAR(150) NOT NULL,
    tier_rank            SMALLINT NOT NULL,
    monthly_price        NUMERIC(14,4),
    annual_monthly_price NUMERIC(14,4),
    currency             CHAR(3),
    pricing_model        VARCHAR(20) NOT NULL,
    price_text           VARCHAR(100),
    recorded_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_pp_url_tier_time ON price_points (monitored_url_id, tier_key, recorded_at DESC);
CREATE INDEX idx_pp_workspace_time ON price_points (workspace_id, recorded_at DESC);

CREATE TABLE change_events (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id         UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    monitored_url_id     UUID NOT NULL REFERENCES monitored_urls(id) ON DELETE CASCADE,
    previous_snapshot_id UUID REFERENCES crawl_snapshots(id) ON DELETE SET NULL,
    current_snapshot_id  UUID NOT NULL REFERENCES crawl_snapshots(id) ON DELETE CASCADE,
    severity             VARCHAR(10) NOT NULL CHECK (severity IN ('HIGH', 'MEDIUM', 'LOW')),
    state                VARCHAR(25) NOT NULL
                         CHECK (state IN ('PENDING_CONFIRMATION', 'CONFIRMED', 'NEEDS_REVIEW', 'DISMISSED', 'DISCARDED')),
    anomaly_reasons      JSONB NOT NULL DEFAULT '[]'::jsonb,
    summary_text         TEXT NOT NULL,
    diff_payload         JSONB NOT NULL,
    is_read              BOOLEAN NOT NULL DEFAULT FALSE,
    detected_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    confirmed_at         TIMESTAMPTZ,
    reviewed_by          UUID REFERENCES users(id) ON DELETE SET NULL,
    reviewed_at          TIMESTAMPTZ
);
CREATE INDEX idx_changes_feed ON change_events (workspace_id, detected_at DESC, id DESC);
CREATE INDEX idx_changes_url ON change_events (monitored_url_id);
CREATE INDEX idx_changes_unread_high ON change_events (workspace_id, detected_at DESC)
    WHERE state = 'CONFIRMED' AND is_read = FALSE;

CREATE TABLE crawl_jobs (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    monitored_url_id        UUID NOT NULL REFERENCES monitored_urls(id) ON DELETE CASCADE,
    workspace_id            UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    kind                    VARCHAR(15) NOT NULL CHECK (kind IN ('SCHEDULED', 'MANUAL', 'CONFIRMATION')),
    status                  VARCHAR(10) NOT NULL DEFAULT 'QUEUED'
                            CHECK (status IN ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
    run_at                  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    attempts                INT NOT NULL DEFAULT 0,
    max_attempts            INT NOT NULL DEFAULT 3,
    locked_by               VARCHAR(60),
    locked_at               TIMESTAMPTZ,
    requested_by            UUID REFERENCES users(id) ON DELETE SET NULL,
    related_change_event_id UUID REFERENCES change_events(id) ON DELETE SET NULL,
    last_error_code         VARCHAR(40),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at             TIMESTAMPTZ
);
-- At most one active job per URL: stops scan spam and scheduler double-fire.
CREATE UNIQUE INDEX uq_jobs_one_active_per_url ON crawl_jobs (monitored_url_id)
    WHERE status IN ('QUEUED', 'RUNNING');
CREATE INDEX idx_jobs_claim ON crawl_jobs (run_at) WHERE status = 'QUEUED';

CREATE TABLE usage_daily (
    workspace_id      UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    day               DATE NOT NULL,
    scans             INT NOT NULL DEFAULT 0,
    llm_calls         INT NOT NULL DEFAULT 0,
    prompt_tokens     BIGINT NOT NULL DEFAULT 0,
    completion_tokens BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (workspace_id, day)
);

CREATE TABLE alert_channels (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id    UUID NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    type            VARCHAR(10) NOT NULL CHECK (type IN ('SLACK', 'DISCORD')),
    label           VARCHAR(80) NOT NULL,
    webhook_url_enc BYTEA NOT NULL,
    webhook_host    VARCHAR(100) NOT NULL,
    min_severity    VARCHAR(10) NOT NULL DEFAULT 'HIGH' CHECK (min_severity IN ('HIGH', 'MEDIUM', 'LOW')),
    enabled         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_channels_workspace ON alert_channels (workspace_id);

CREATE TABLE alert_deliveries (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    change_event_id UUID NOT NULL REFERENCES change_events(id) ON DELETE CASCADE,
    channel_id      UUID NOT NULL REFERENCES alert_channels(id) ON DELETE CASCADE,
    status          VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    attempts        INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_error_code VARCHAR(40),
    sent_at         TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (change_event_id, channel_id)
);
CREATE INDEX idx_deliveries_due ON alert_deliveries (next_attempt_at) WHERE status = 'PENDING';

CREATE TABLE audit_log (
    id           BIGSERIAL PRIMARY KEY,
    workspace_id UUID,
    user_id      UUID,
    action       VARCHAR(60) NOT NULL,
    target_type  VARCHAR(40),
    target_id    VARCHAR(64),
    ip           VARCHAR(45),
    details      JSONB,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_audit_workspace_time ON audit_log (workspace_id, created_at DESC);
