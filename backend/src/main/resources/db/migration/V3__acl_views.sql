-- =========================================================
-- SecureRAG · V3 便于演示和评测的辅助视图 / 函数
-- 注意：生产判权在应用层 RowFilterInjector 完成，这里仅用于验证与评测
-- =========================================================

-- 某用户可见的文档（与 AclRetriever 中的过滤条件保持一致）
CREATE OR REPLACE FUNCTION visible_docs(p_user_id BIGINT)
RETURNS TABLE (doc_id BIGINT, title VARCHAR) LANGUAGE sql STABLE AS $$
    SELECT d.id, d.title
    FROM doc d
    JOIN sys_user u ON u.id = p_user_id
    WHERE d.security_level <= u.security_level
      AND (d.dept_id IS NULL OR d.dept_id = u.dept_id OR u.role IN ('ADMIN','FINANCE'))
$$;

-- 某用户可见的订单行数（用来验证行级过滤：sales_wang 只能看到华东）
CREATE OR REPLACE FUNCTION visible_order_count(p_user_id BIGINT)
RETURNS BIGINT LANGUAGE sql STABLE AS $$
    SELECT count(*)
    FROM sales_order o
    JOIN sys_user u ON u.id = p_user_id
    WHERE cardinality(u.region_ids) = 0 OR o.region_id = ANY (u.region_ids)
$$;
