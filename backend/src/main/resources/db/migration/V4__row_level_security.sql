-- =========================================================
-- SecureRAG · V4 数据库行级安全（第 3 道防线 / 兜底）
-- 即使应用层改写被绕过，只读账号在未设置会话变量时也查不到任何行。
-- 表的所有者（应用主账号）不受 RLS 影响，所以只对只读账号生效。
-- =========================================================
ALTER TABLE crm_customer ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_order  ENABLE ROW LEVEL SECURITY;

CREATE POLICY ro_region_customer ON crm_customer
    FOR SELECT TO securerag_readonly
    USING (
        current_setting('securerag.unrestricted', true) = 'on'
        OR region_id = ANY (string_to_array(current_setting('securerag.region_ids', true), ',')::smallint[])
    );

CREATE POLICY ro_region_order ON sales_order
    FOR SELECT TO securerag_readonly
    USING (
        current_setting('securerag.unrestricted', true) = 'on'
        OR region_id = ANY (string_to_array(current_setting('securerag.region_ids', true), ',')::smallint[])
    );
-- 会话变量未设置时 current_setting(..., true) 返回 NULL → 条件为 NULL → 拒绝该行
