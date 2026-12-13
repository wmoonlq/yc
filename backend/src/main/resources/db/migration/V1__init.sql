-- 影创工作台 V1：初始 schema
-- 与 JPA 实体一一对应（app_user / project / canvas_node / generation_task /
-- text_request / usage_daily / upstream_call_log）。
-- 保持可移植：不写 ENGINE / CHARSET，MySQL 默认即 InnoDB + utf8mb4。

CREATE TABLE app_user (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    username         VARCHAR(64)  NOT NULL,
    password_hash    VARCHAR(200) NOT NULL,
    display_name     VARCHAR(64),
    role             VARCHAR(16)  NOT NULL,
    daily_quota_mp   BIGINT,
    monthly_quota_mp BIGINT,
    status           VARCHAR(16)  NOT NULL,
    created_at       DATETIME(6)  NOT NULL,
    updated_at       DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_app_user_username UNIQUE (username)
);

CREATE TABLE project (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    public_id     VARCHAR(26) NOT NULL,
    owner_id      BIGINT      NOT NULL,
    upstream_id   VARCHAR(64),
    name          VARCHAR(120) NOT NULL,
    mode          VARCHAR(16) NOT NULL,
    ratio         VARCHAR(8)  NOT NULL,
    resolution    VARCHAR(8)  NOT NULL,
    style_json    TEXT,
    viewport_json TEXT,
    status        VARCHAR(16) NOT NULL,
    created_at    DATETIME(6) NOT NULL,
    updated_at    DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_project_public_id UNIQUE (public_id)
);

CREATE INDEX idx_project_owner ON project (owner_id);
CREATE INDEX idx_project_upstream ON project (upstream_id);

CREATE TABLE canvas_node (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    project_id BIGINT      NOT NULL,
    node_id    VARCHAR(64) NOT NULL,
    node_type  VARCHAR(48) NOT NULL,
    position_x INT         NOT NULL,
    position_y INT         NOT NULL,
    data_json  TEXT,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_node_project_node UNIQUE (project_id, node_id)
);

CREATE TABLE generation_task (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    task_id          VARCHAR(40)  NOT NULL,
    owner_id         BIGINT       NOT NULL,
    project_id       BIGINT       NOT NULL,
    node_id          VARCHAR(64)  NOT NULL,
    active_node_key  VARCHAR(64),
    media_type       VARCHAR(8)   NOT NULL,
    provider_id      VARCHAR(80)  NOT NULL,
    model_id         VARCHAR(80)  NOT NULL,
    request_json     TEXT,
    prompt           VARCHAR(512),
    request_hash     VARCHAR(64),
    state            VARCHAR(20)  NOT NULL,
    submit_state     VARCHAR(20),
    upstream_state   VARCHAR(20),
    price_estimate_mp BIGINT,
    cost_mp          BIGINT,
    result_path      VARCHAR(512),
    error_code       VARCHAR(64),
    error_message    VARCHAR(1024),
    attempts         INT          NOT NULL,
    fail_streak      INT          NOT NULL,
    next_poll_at     DATETIME(6),
    last_poll_at     DATETIME(6),
    trace_id         VARCHAR(32),
    created_at       DATETIME(6)  NOT NULL,
    submitted_at     DATETIME(6),
    finished_at      DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_task_task_id UNIQUE (task_id),
    CONSTRAINT uk_task_active_node UNIQUE (active_node_key)
);

CREATE INDEX idx_task_poll ON generation_task (state, next_poll_at);
CREATE INDEX idx_task_owner ON generation_task (owner_id, id);
CREATE INDEX idx_task_project ON generation_task (project_id);

CREATE TABLE text_request (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    request_id    VARCHAR(40) NOT NULL,
    owner_id      BIGINT      NOT NULL,
    project_id    BIGINT      NOT NULL,
    provider_id   VARCHAR(80) NOT NULL,
    model_id      VARCHAR(80) NOT NULL,
    prompt_bytes  INT         NOT NULL,
    status        VARCHAR(16) NOT NULL,
    answer_text   TEXT,
    error_message VARCHAR(512),
    trace_id      VARCHAR(32),
    started_at    DATETIME(6) NOT NULL,
    finished_at   DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_text_request_id UNIQUE (request_id)
);

CREATE INDEX idx_text_owner ON text_request (owner_id, id);

CREATE TABLE usage_daily (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    user_id      BIGINT      NOT NULL,
    stat_day     DATE        NOT NULL,
    spent_mp     BIGINT      NOT NULL,
    task_count   INT         NOT NULL,
    failed_count INT         NOT NULL,
    updated_at   DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_usage_user_day UNIQUE (user_id, stat_day)
);

CREATE INDEX idx_usage_day ON usage_daily (stat_day);

CREATE TABLE upstream_call_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    trace_id    VARCHAR(32),
    endpoint    VARCHAR(120) NOT NULL,
    http_status INT          NOT NULL,
    duration_ms INT          NOT NULL,
    error_code  VARCHAR(64),
    created_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id)
);

CREATE INDEX idx_upstream_call_trace ON upstream_call_log (trace_id);
CREATE INDEX idx_upstream_call_created ON upstream_call_log (created_at);
