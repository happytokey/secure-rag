-- =========================================================
-- SecureRAG · V6 API 令牌（给 MCP 客户端用）
-- 只存 SHA-256 哈希，明文令牌只在签发时返回一次
-- =========================================================
CREATE TABLE sys_api_token (
    id            BIGSERIAL    PRIMARY KEY,
    user_id       BIGINT       NOT NULL REFERENCES sys_user(id),
    name          VARCHAR(64)  NOT NULL,              -- 例如 "Claude Desktop - 王经理"
    token_hash    CHAR(64)     NOT NULL UNIQUE,
    token_prefix  VARCHAR(12)  NOT NULL,              -- 便于在列表里辨认，例如 srk_AbCd1234
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at    TIMESTAMPTZ  NOT NULL,
    revoked_at    TIMESTAMPTZ,
    last_used_at  TIMESTAMPTZ
);
CREATE INDEX idx_api_token_user ON sys_api_token(user_id);
