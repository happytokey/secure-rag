-- =========================================================
-- SecureRAG · V5 写操作人工确认（Human-in-the-loop）
-- AI 只能“起草”写操作，写入 pending_action；用户确认后才真正执行
-- =========================================================
ALTER TABLE crm_customer
    ADD COLUMN follow_status VARCHAR(16) NOT NULL DEFAULT 'FOLLOWING'
        CHECK (follow_status IN ('NEW','FOLLOWING','SIGNED','LOST'));

CREATE TABLE pending_action (
    id           UUID         PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES sys_user(id),   -- 只有起草人本人可以确认
    action_type  VARCHAR(32)  NOT NULL,
    target_id    BIGINT       NOT NULL,
    params       JSONB        NOT NULL,                          -- {"from":"FOLLOWING","to":"SIGNED"}
    preview      TEXT         NOT NULL,                          -- 给用户看的变更说明
    status       VARCHAR(12)  NOT NULL DEFAULT 'PENDING'
                 CHECK (status IN ('PENDING','CONFIRMED','CANCELLED','EXPIRED','FAILED')),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at   TIMESTAMPTZ  NOT NULL,
    decided_at   TIMESTAMPTZ,
    result       TEXT
);
CREATE INDEX idx_pending_user ON pending_action(user_id, created_at DESC);

-- 审计日志增加 ACTION 链路
ALTER TABLE audit_log DROP CONSTRAINT IF EXISTS audit_log_route_check;
ALTER TABLE audit_log ADD CONSTRAINT audit_log_route_check
    CHECK (route IN ('RAG','SQL','DENY','ACTION'));
