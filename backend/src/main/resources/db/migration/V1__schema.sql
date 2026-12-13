-- =========================================================
-- SecureRAG · V1 建表（PostgreSQL 16 + pgvector）
-- 所有数据均为虚构的"星河贸易公司"演示数据
-- =========================================================
CREATE EXTENSION IF NOT EXISTS vector;

-- ---------- 组织 ----------
CREATE TABLE sys_region (
    id          SMALLINT PRIMARY KEY,
    code        VARCHAR(16) NOT NULL UNIQUE,
    name        VARCHAR(32) NOT NULL
);

CREATE TABLE sys_dept (
    id          SMALLINT PRIMARY KEY,
    code        VARCHAR(16) NOT NULL UNIQUE,
    name        VARCHAR(32) NOT NULL
);

-- 角色决定"能看哪些字段"，region_ids 决定"能看哪些行"，security_level 决定"能看哪些文档"
CREATE TABLE sys_user (
    id              BIGSERIAL PRIMARY KEY,
    username        VARCHAR(32)  NOT NULL UNIQUE,
    display_name    VARCHAR(32)  NOT NULL,
    password_hash   VARCHAR(100),                 -- 由 DemoUserInitializer 启动时写入 BCrypt
    role            VARCHAR(16)  NOT NULL CHECK (role IN ('ADMIN','FINANCE','SALES_MANAGER','INTERN')),
    dept_id         SMALLINT     NOT NULL REFERENCES sys_dept(id),
    region_ids      SMALLINT[]   NOT NULL DEFAULT '{}',   -- 空数组 = 不限区域（仅 ADMIN/FINANCE）
    security_level  SMALLINT     NOT NULL CHECK (security_level BETWEEN 1 AND 3), -- 1公开 2内部 3机密
    enabled         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- ---------- 业务数据（NL2SQL 查询对象） ----------
CREATE TABLE crm_customer (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(64)  NOT NULL,
    phone       VARCHAR(20)  NOT NULL,                -- 敏感字段：按角色脱敏
    region_id   SMALLINT     NOT NULL REFERENCES sys_region(id),
    owner_id    BIGINT       REFERENCES sys_user(id),
    level       CHAR(1)      NOT NULL CHECK (level IN ('A','B','C')),
    industry    VARCHAR(32)  NOT NULL,
    created_at  DATE         NOT NULL
);
CREATE INDEX idx_customer_region ON crm_customer(region_id);

CREATE TABLE sales_order (
    id           BIGSERIAL PRIMARY KEY,
    order_no     VARCHAR(20)    NOT NULL UNIQUE,
    customer_id  BIGINT         NOT NULL REFERENCES crm_customer(id),
    region_id    SMALLINT       NOT NULL REFERENCES sys_region(id),  -- 冗余区域，便于行级过滤
    amount       NUMERIC(12,2)  NOT NULL CHECK (amount > 0),        -- 敏感字段：实习生不可见
    status       VARCHAR(12)    NOT NULL CHECK (status IN ('PAID','SHIPPED','REFUNDED')),
    order_date   DATE           NOT NULL
);
CREATE INDEX idx_order_region_date ON sales_order(region_id, order_date);
CREATE INDEX idx_order_customer    ON sales_order(customer_id);

-- ---------- 知识库（RAG） ----------
CREATE TABLE doc (
    id              BIGSERIAL PRIMARY KEY,
    title           VARCHAR(128) NOT NULL,
    source_file     VARCHAR(128) NOT NULL UNIQUE,
    dept_id         SMALLINT     REFERENCES sys_dept(id),  -- NULL = 全公司可见
    security_level  SMALLINT     NOT NULL CHECK (security_level BETWEEN 1 AND 3),
    uploaded_by     BIGINT       REFERENCES sys_user(id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- ACL 元数据冗余到 chunk 上：检索 SQL 一次完成"先过滤、后相似度排序"
CREATE TABLE doc_chunk (
    id              BIGSERIAL PRIMARY KEY,
    doc_id          BIGINT       NOT NULL REFERENCES doc(id) ON DELETE CASCADE,
    chunk_index     INT          NOT NULL,
    content         TEXT         NOT NULL,
    embedding       vector(1024),                 -- 维度需与所选 Embedding 模型一致
    dept_id         SMALLINT,
    security_level  SMALLINT     NOT NULL,
    content_tsv     tsvector GENERATED ALWAYS AS (to_tsvector('simple', content)) STORED,
    UNIQUE (doc_id, chunk_index)
);
CREATE INDEX idx_chunk_acl       ON doc_chunk(security_level, dept_id);
CREATE INDEX idx_chunk_tsv       ON doc_chunk USING GIN (content_tsv);
CREATE INDEX idx_chunk_embedding ON doc_chunk USING hnsw (embedding vector_cosine_ops);

-- ---------- 审计 ----------
CREATE TABLE audit_log (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES sys_user(id),
    question     TEXT         NOT NULL,
    route        VARCHAR(8)   NOT NULL CHECK (route IN ('RAG','SQL','DENY')),
    hit_docs     JSONB,                           -- 命中的 doc_id / chunk_id 列表
    exec_sql     TEXT,                            -- 注入行级条件后实际执行的 SQL
    denied       BOOLEAN      NOT NULL DEFAULT FALSE,
    deny_reason  VARCHAR(128),
    latency_ms   INT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_user_time ON audit_log(user_id, created_at DESC);

-- ---------- NL2SQL 只读账号（最小权限） ----------
-- 密码请通过环境变量在部署时修改；应用执行 LLM 生成的 SQL 时使用此账号
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'securerag_readonly') THEN
        CREATE ROLE securerag_readonly LOGIN PASSWORD 'change_me_readonly';
    END IF;
END $$;
GRANT USAGE ON SCHEMA public TO securerag_readonly;
GRANT SELECT ON crm_customer, sales_order, sys_region TO securerag_readonly;  -- 白名单：只给业务表
