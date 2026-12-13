-- 迁移完成后手动执行，确认种子数据与权限设计符合预期
SELECT 'users'     AS item, count(*) FROM sys_user
UNION ALL SELECT 'customers', count(*) FROM crm_customer
UNION ALL SELECT 'orders',    count(*) FROM sales_order
UNION ALL SELECT 'docs',      count(*) FROM doc;
-- 期望：4 / 200 / 2000 / 10

-- 各区域订单分布（应大致均匀）
SELECT r.name, count(*) AS orders, round(sum(o.amount)) AS total
FROM sales_order o JOIN sys_region r ON r.id = o.region_id
GROUP BY r.name ORDER BY r.name;

-- 行级权限：sales_wang 只能看到华东订单（约 500 条），cfo_li 看到全部 2000 条
SELECT u.username, visible_order_count(u.id) FROM sys_user u ORDER BY u.id;

-- 文档权限：intern_chen 应只看到 4 份公开文档，看不到"年终奖分配方案"
SELECT u.username, count(v.*) AS visible_docs,
       bool_or(v.title LIKE '%年终奖%') AS can_see_bonus
FROM sys_user u CROSS JOIN LATERAL visible_docs(u.id) v
GROUP BY u.username ORDER BY u.username;
