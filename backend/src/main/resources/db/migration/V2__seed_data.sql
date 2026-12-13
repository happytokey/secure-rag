-- =========================================================
-- SecureRAG · V2 种子数据（全部虚构）
-- 4 区域 / 3 部门 / 4 演示账号 / 200 客户 / 2000 订单 / 10 份文档元数据
-- 使用 setseed 保证每次生成的数据一致，评测结果可复现
-- =========================================================
SELECT setseed(0.42);

INSERT INTO sys_region (id, code, name) VALUES
 (1,'EAST','华东'), (2,'SOUTH','华南'), (3,'NORTH','华北'), (4,'WEST','西部');

INSERT INTO sys_dept (id, code, name) VALUES
 (1,'SALES','销售部'), (2,'FIN','财务部'), (3,'HR','人力资源部');

-- 密码统一由应用启动时写入（见 DemoUserInitializer），演示密码 demo123
INSERT INTO sys_user (username, display_name, role, dept_id, region_ids, security_level) VALUES
 ('admin',      '系统管理员',     'ADMIN',         3, '{}',  3),
 ('cfo_li',     '李总（财务总监）', 'FINANCE',       2, '{}',  3),
 ('sales_wang', '王经理（华东销售）','SALES_MANAGER', 1, '{1}', 2),
 ('intern_chen','陈同学（实习生）', 'INTERN',        1, '{1}', 1);

-- ---------- 200 个客户 ----------
INSERT INTO crm_customer (name, phone, region_id, owner_id, level, industry, created_at)
SELECT
    (ARRAY['星辰','海川','鼎盛','汇通','启明','远航','联创','恒信','瑞丰','云帆'])[1 + (g % 10)]
      || (ARRAY['科技','贸易','实业','电子','食品','物流','医疗','建材'])[1 + ((g / 10) % 8)]
      || '有限公司' || lpad(g::text, 3, '0'),
    '13' || lpad((floor(random() * 1e9))::bigint::text, 9, '0'),
    1 + (g % 4),
    CASE WHEN g % 4 = 0 THEN (SELECT id FROM sys_user WHERE username = 'sales_wang') END,
    (ARRAY['A','B','B','C','C'])[1 + floor(random() * 5)::int],
    (ARRAY['制造','零售','医疗','物流','餐饮'])[1 + floor(random() * 5)::int],
    DATE '2023-01-01' + floor(random() * 900)::int
FROM generate_series(1, 200) AS g;
-- 说明：g % 4 = 0 → region_id = 1（华东），并归属 sales_wang，便于演示"只看自己区域"

-- ---------- 2000 条订单（2025-01 ~ 2026-11） ----------
-- 先在子查询里为每条订单确定随机客户序号和日期（random() 每行只求值一次），再关联客户
INSERT INTO sales_order (order_no, customer_id, region_id, amount, status, order_date)
SELECT
    'SO' || to_char(r.d, 'YYYYMM') || lpad(r.g::text, 6, '0'),
    c.id,
    c.region_id,
    round((CASE c.level WHEN 'A' THEN 20000 WHEN 'B' THEN 8000 ELSE 2000 END
           * (0.5 + random() * 1.5))::numeric, 2),
    (ARRAY['PAID','PAID','PAID','SHIPPED','REFUNDED'])[1 + floor(random() * 5)::int],
    r.d
FROM (
    SELECT g,
           1 + floor(random() * 200)::int                 AS cust_seq,
           DATE '2025-01-01' + floor(random() * 700)::int AS d
    FROM generate_series(1, 2000) AS g
) r
JOIN (
    SELECT id, region_id, level, row_number() OVER (ORDER BY id) AS seq
    FROM crm_customer
) c ON c.seq = r.cust_seq;

-- ---------- 10 份文档元数据（正文在 /seed-docs，由 DocIngestService 导入并切块向量化） ----------
INSERT INTO doc (title, source_file, dept_id, security_level, uploaded_by) VALUES
 ('员工手册（2026版）',        'employee-handbook.md',     NULL, 1, 1),
 ('差旅与报销制度',            'expense-policy.md',        NULL, 1, 1),
 ('产品手册：星河智能仓储系统', 'product-manual.md',        NULL, 1, 1),
 ('客户服务 SLA 标准',         'service-sla.md',           1,    1, 1),
 ('销售提成计算规则',          'sales-commission.md',      1,    2, 1),
 ('华东区 2026 渠道策略',      'east-channel-strategy.md', 1,    2, 3),
 ('季度预算编制指引',          'budget-guideline.md',      2,    2, 2),
 ('2026 年终奖分配方案',       'annual-bonus-2026.md',     3,    3, 1),
 ('薪酬职级体系',              'salary-bands.md',          3,    3, 1),
 ('董事会财务简报（Q3）',      'board-finance-q3.md',      2,    3, 2);
