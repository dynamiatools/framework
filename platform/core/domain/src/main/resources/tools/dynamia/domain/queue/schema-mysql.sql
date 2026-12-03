CREATE TABLE dyn_queue (
    id           BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    queue_name   VARCHAR(60)   NOT NULL,
    account_id   BIGINT        NOT NULL DEFAULT 0,
    dedup_key    VARCHAR(120)  NULL,
    payload      LONGTEXT      NULL,
    status       SMALLINT      NOT NULL DEFAULT 0,
    attempts     INT           NOT NULL DEFAULT 0,
    max_attempts INT           NOT NULL,
    available_at BIGINT        NOT NULL,
    created_at   BIGINT        NOT NULL,
    last_error   VARCHAR(1000) NULL,
    CONSTRAINT uk_dyn_queue_key UNIQUE (queue_name, account_id, dedup_key),
    INDEX idx_dyn_queue_claim (queue_name, status, available_at, id)
)
