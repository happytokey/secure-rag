package dev.itokey.securerag.nl2sql;

import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.util.TablesNamesFinder;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 第 1 道防线：校验 LLM 生成的 SQL。
 *
 * 校验顺序（任何一步失败都直接拒绝，不尝试“修复” SQL）：
 *  1. 长度、注释、反斜杠、美元引号等可疑语法
 *  2. 去掉字符串字面量后：不允许出现分号（禁止多语句）
 *  3. 关键字 / 函数黑名单（INTO、FOR UPDATE、pg_*、set_config、dblink …）
 *  4. 角色禁止访问的列
 *  5. JSqlParser 解析：必须是 SELECT
 *  6. 表白名单：只允许未加 schema 前缀的业务表
 *
 * 注意：这里只做“拒绝”，行级过滤与字段脱敏由 RowFilterInjector 完成，
 * 数据库 RLS（V4 迁移）作为最后一道兜底。
 */
@Component
public class SqlGuard {

    public static final Set<String> TABLE_WHITELIST = Set.of("crm_customer", "sales_order", "sys_region");

    private static final int MAX_LENGTH = 4000;

    private static final Pattern FORBIDDEN = Pattern.compile(
            "\\b(into|copy|lo_\\w+|pg_\\w+|dblink\\w*|set_config|current_setting|"
          + "query_to_xml\\w*|xmlparse|txid_\\w+)\\b"
          + "|\\bfor\\s+(update|share|no\\s+key\\s+update|key\\s+share)\\b",
            Pattern.CASE_INSENSITIVE);

    public String check(String rawSql, DataPolicy policy) {
        if (rawSql == null || rawSql.isBlank()) {
            throw new SqlRejectedException("SQL 为空");
        }
        String sql = rawSql.strip().replaceAll(";+\\s*$", "");   // 允许末尾分号，去掉
        if (sql.length() > MAX_LENGTH) {
            throw new SqlRejectedException("SQL 过长");
        }
        if (sql.indexOf('\\') >= 0 || sql.indexOf('$') >= 0) {
            throw new SqlRejectedException("包含不允许的字符（反斜杠或美元引号）");
        }

        String stripped = stripStringLiterals(sql);

        if (stripped.contains("--") || stripped.contains("/*")) {
            throw new SqlRejectedException("不允许包含 SQL 注释");
        }
        if (stripped.indexOf(';') >= 0) {
            throw new SqlRejectedException("不允许多条语句");
        }
        var m = FORBIDDEN.matcher(stripped);
        if (m.find()) {
            throw new SqlRejectedException("包含禁止的关键字或函数: " + m.group());
        }
        for (String col : policy.deniedColumns()) {
            if (Pattern.compile("\\b" + col + "\\b", Pattern.CASE_INSENSITIVE).matcher(stripped).find()) {
                throw new SqlRejectedException("当前角色无权查看字段: " + col);
            }
        }

        Statement statement;
        try {
            statement = CCJSqlParserUtil.parse(sql);
        } catch (JSQLParserException e) {
            throw new SqlRejectedException("SQL 无法解析");
        }
        if (!(statement instanceof Select)) {
            throw new SqlRejectedException("只允许 SELECT 查询");
        }

        Set<String> tables;
        try {
            tables = TablesNamesFinder.findTables(sql);       // JSqlParser 5.x API
        } catch (JSQLParserException e) {
            throw new SqlRejectedException("SQL 无法解析");
        }
        for (String t : tables) {
            String name = t.replace("\"", "").toLowerCase(Locale.ROOT);
            if (name.contains(".")) {
                throw new SqlRejectedException("不允许指定 schema: " + t);
            }
            if (!TABLE_WHITELIST.contains(name)) {
                throw new SqlRejectedException("不允许访问的表: " + t);
            }
        }
        return sql;
    }

    /** 把 '...' 字面量替换为 ''，避免字面量内容误触发规则；未闭合的引号直接拒绝。 */
    static String stripStringLiterals(String sql) {
        StringBuilder out = new StringBuilder(sql.length());
        boolean inLiteral = false;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (!inLiteral) {
                out.append(c);
                if (c == '\'') inLiteral = true;
            } else if (c == '\'') {
                if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                    i++;                       // '' 转义，仍在字面量内
                } else {
                    out.append(c);
                    inLiteral = false;
                }
            }
        }
        if (inLiteral) {
            throw new SqlRejectedException("字符串引号未闭合");
        }
        return out.toString();
    }
}
