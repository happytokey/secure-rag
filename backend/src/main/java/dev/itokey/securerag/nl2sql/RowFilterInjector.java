package dev.itokey.securerag.nl2sql;

import dev.itokey.securerag.security.UserContext;
import org.springframework.stereotype.Component;

import java.util.stream.Collectors;

/**
 * 第 2 道防线：用“同名 CTE 遮蔽真实表”的方式注入行级过滤与字段脱敏。
 *
 * PostgreSQL 中，未加 schema 前缀的表名会优先解析为同名 CTE。
 * 因此把 LLM 的 SQL 包进子查询，并在外层定义同名 CTE：
 *
 *   WITH crm_customer AS (SELECT ... FROM public.crm_customer WHERE <行级条件>),
 *        sales_order  AS (SELECT ... FROM public.sales_order  WHERE <行级条件>)
 *   SELECT * FROM ( <LLM SQL> ) AS secure_q LIMIT 500
 *
 * 好处：
 *  - 不需要改写 AST，JOIN / 子查询 / 聚合 / 别名都自动生效，与 JSqlParser 版本无关
 *  - 脱敏在 CTE 的列表达式里完成，LLM 用别名（phone AS p）也绕不过去
 * 前提：SqlGuard 已拒绝带 schema 前缀的表名（如 public.sales_order）。
 */
@Component
public class RowFilterInjector {

    public static final int MAX_ROWS = 500;

    public String rewrite(String guardedSql, UserContext user, DataPolicy policy) {
        String rowFilter = rowFilter(user, policy);

        String phoneExpr = policy.maskPhone()
                ? "CASE WHEN length(phone) >= 7 THEN left(phone, 3) || '****' || right(phone, 4) ELSE '****' END"
                : "phone";
        String amountExpr = policy.hideAmount() ? "NULL::numeric(12,2)" : "amount";

        return """
            WITH crm_customer AS (
                SELECT id, name, %s AS phone, region_id, owner_id, level, industry, created_at, follow_status
                FROM public.crm_customer WHERE %s
            ),
            sales_order AS (
                SELECT id, order_no, customer_id, region_id, %s AS amount, status, order_date
                FROM public.sales_order WHERE %s
            )
            SELECT * FROM (
            %s
            ) AS secure_q
            LIMIT %d""".formatted(phoneExpr, rowFilter, amountExpr, rowFilter, guardedSql, MAX_ROWS);
    }

    /** regionIds 来自数据库中的用户记录（数值），可以安全地内联。 */
    static String rowFilter(UserContext user, DataPolicy policy) {
        if (policy.unrestrictedRows()) {
            return "TRUE";
        }
        if (user.regionIds().isEmpty()) {
            return "FALSE";                       // 受限角色却没有区域 → 什么都看不到
        }
        String ids = user.regionIds().stream().sorted()
                .map(String::valueOf).collect(Collectors.joining(","));
        return "region_id = ANY ('{" + ids + "}'::smallint[])";
    }
}
