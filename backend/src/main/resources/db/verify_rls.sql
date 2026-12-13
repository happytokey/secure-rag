-- 以只读账号连接后执行：
--   docker compose exec postgres psql -U securerag_readonly -d securerag -f /path/verify_rls.sql
-- （或在本机 psql 中连接 securerag_readonly，密码见 V1 / 环境变量）

-- 1) 未设置会话变量：应返回 0
SELECT count(*) AS no_context FROM sales_order;

-- 2) 模拟华东销售经理：约 500
BEGIN;
SELECT set_config('securerag.region_ids', '1', true);
SELECT count(*) AS east_only FROM sales_order;
COMMIT;

-- 3) 模拟财务总监：2000
BEGIN;
SELECT set_config('securerag.unrestricted', 'on', true);
SELECT count(*) AS all_rows FROM sales_order;
COMMIT;

-- 4) 只读账号不能写：应报 permission denied
UPDATE sales_order SET amount = 0 WHERE id = 1;
