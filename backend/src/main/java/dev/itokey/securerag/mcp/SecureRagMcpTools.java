package dev.itokey.securerag.mcp;

import dev.itokey.securerag.audit.AuditLogger;
import dev.itokey.securerag.nl2sql.DataPolicy;
import dev.itokey.securerag.nl2sql.SchemaCatalog;
import dev.itokey.securerag.nl2sql.SecureSqlExecutor;
import dev.itokey.securerag.nl2sql.SqlRejectedException;
import dev.itokey.securerag.rag.AclRetriever;
import dev.itokey.securerag.rag.RetrievedChunk;
import dev.itokey.securerag.security.InvalidTokenException;
import dev.itokey.securerag.security.UserContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 通过 MCP 暴露给 Claude Desktop / Cursor 的工具。
 *
 * 关键点：外部 AI 可以自己写 SQL，但 SQL 仍然走 SqlGuard → RowFilterInjector → 只读账号 + RLS，
 * 和站内聊天完全同一条权限链路。身份来自令牌，不来自工具参数。
 */
@Component
@Profile("mcp")
public class SecureRagMcpTools {

    static final int MAX_RETURN_ROWS = 100;

    private final McpCurrentUser currentUser;
    private final SchemaCatalog schemaCatalog;
    private final SecureSqlExecutor sqlExecutor;
    private final AclRetriever retriever;
    private final AuditLogger audit;

    public SecureRagMcpTools(McpCurrentUser currentUser, SchemaCatalog schemaCatalog,
                             SecureSqlExecutor sqlExecutor, AclRetriever retriever, AuditLogger audit) {
        this.currentUser = currentUser;
        this.schemaCatalog = schemaCatalog;
        this.sqlExecutor = sqlExecutor;
        this.retriever = retriever;
        this.audit = audit;
    }

    public record WhoAmI(String username, String role, List<Short> regionIds, int securityLevel,
                         boolean canSeeAmount, boolean phoneMasked, String note) { }

    public record SqlResult(String status, String message, String executedSql,
                            List<Map<String, Object>> rows, boolean truncated) { }

    public record DocHit(int no, String docTitle, int section, String content,
                         double vectorDistance, boolean keywordHit, double rrfScore) { }

    public record SearchResult(String status, String message, List<DocHit> hits) { }

    // ------------------------------------------------------------------ whoami

    @Tool(name = "whoami", description = "返回当前 SecureRAG 身份及其数据权限范围（区域、密级、是否能看金额、手机号是否脱敏）。")
    public WhoAmI whoami() {
        UserContext u = currentUser.get();
        DataPolicy p = DataPolicy.forRole(u.role());
        List<Short> regions = u.regionIds().stream().sorted().toList();
        return new WhoAmI(u.username(), u.role().name(), regions, u.securityLevel(),
                !p.hideAmount(), p.maskPhone(),
                "区域 ID：1 华东、2 华南、3 华北、4 西部；regionIds 为空表示不限区域。");
    }

    // ------------------------------------------------------------------ schema

    @Tool(name = "describe_schema", description = "返回当前身份可查询的表结构。写 SQL 之前先调用它，只能使用这里列出的表和列。")
    public String describeSchema() {
        UserContext u = currentUser.get();
        return schemaCatalog.describe(DataPolicy.forRole(u.role()))
                + "\n-- 说明：行级过滤和字段脱敏由服务端按你的身份自动注入，不需要也无法在 SQL 里自行处理权限。";
    }

    // ------------------------------------------------------------------ SQL

    @Tool(name = "run_readonly_sql", description = """
            在 SecureRAG 中执行一条只读 PostgreSQL 查询（SELECT 或 WITH ... SELECT）。
            服务端会按当前身份自动注入行级过滤和字段脱敏。
            限制：只能用 describe_schema 列出的表；不要加 schema 前缀；不要写注释；只能一条语句；结果最多返回 100 行。""")
    public SqlResult runReadonlySql(@ToolParam(description = "一条只读 SELECT 语句") String sql) {
        long start = System.currentTimeMillis();
        UserContext u;
        try {
            u = currentUser.get();
        } catch (InvalidTokenException e) {
            return new SqlResult("UNAUTHORIZED", e.getMessage(), null, List.of(), false);
        }
        try {
            SecureSqlExecutor.QueryResult r = sqlExecutor.execute(sql, u);
            List<Map<String, Object>> rows = r.rows();
            boolean truncated = rows.size() > MAX_RETURN_ROWS;
            if (truncated) rows = rows.subList(0, MAX_RETURN_ROWS);
            audit.log(u.userId(), "[MCP] run_readonly_sql", "SQL", null, r.executedSql(), false, null,
                    System.currentTimeMillis() - start);
            return new SqlResult("OK", "共 " + r.rows().size() + " 行", r.executedSql(), rows, truncated);
        } catch (SqlRejectedException e) {
            audit.log(u.userId(), "[MCP] run_readonly_sql", "DENY", null, sql, true, e.getMessage(),
                    System.currentTimeMillis() - start);
            return new SqlResult("REJECTED", "安全校验未通过：" + e.getMessage(), null, List.of(), false);
        } catch (DataAccessException e) {
            audit.log(u.userId(), "[MCP] run_readonly_sql", "SQL", null, sql, true, "执行失败",
                    System.currentTimeMillis() - start);
            return new SqlResult("SQL_ERROR", "执行失败：" + rootMessage(e), null, List.of(), false);
        }
    }

    // ------------------------------------------------------------------ RAG

    @Tool(name = "search_documents", description = """
            在星河贸易公司的内部文档中做语义 + 关键词混合检索，只返回当前身份有权限的片段。
            用于回答制度、流程、产品、政策类问题；回答时请注明引用的文档名。""")
    public SearchResult searchDocuments(
            @ToolParam(description = "检索问题或关键词") String query,
            @ToolParam(description = "返回片段数，1–10，默认 5", required = false) Integer topK) {
        long start = System.currentTimeMillis();
        UserContext u;
        try {
            u = currentUser.get();
        } catch (InvalidTokenException e) {
            return new SearchResult("UNAUTHORIZED", e.getMessage(), List.of());
        }
        if (query == null || query.isBlank()) {
            return new SearchResult("BAD_REQUEST", "query 不能为空", List.of());
        }
        int k = topK == null ? 5 : Math.min(Math.max(topK, 1), 10);
        try {
            List<RetrievedChunk> chunks = retriever.retrieve(query.strip(), u, k);
            String hitDocs = chunks.stream()
                    .map(c -> "{\"doc_id\":" + c.docId() + ",\"chunk_id\":" + c.chunkId() + "}")
                    .collect(Collectors.joining(",", "[", "]"));
            audit.log(u.userId(), "[MCP] search_documents: " + truncate(query.strip(), 200), "RAG", hitDocs,
                    null, false, chunks.isEmpty() ? "no visible chunks" : null, System.currentTimeMillis() - start);
            if (chunks.isEmpty()) {
                return new SearchResult("NOT_FOUND", "在你有权限访问的资料中未找到相关内容。", List.of());
            }
            List<DocHit> hits = new ArrayList<>();
            for (int i = 0; i < chunks.size(); i++) {
                RetrievedChunk c = chunks.get(i);
                hits.add(new DocHit(i + 1, c.docTitle(), c.chunkIndex() + 1, c.content(),
                        round4(c.vectorDistance()), c.keywordHit(), round4(c.score())));
            }
            return new SearchResult("OK", "命中 " + hits.size() + " 个片段", hits);
        } catch (RuntimeException e) {
            // 常见原因：向量模型未启动或未配置
            return new SearchResult("ERROR", "检索失败：" + rootMessage(e), List.of());
        }
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        String m = t.getMessage();
        return m == null ? t.getClass().getSimpleName() : m.lines().findFirst().orElse(m);
    }

    private static double round4(double v) {
        return Math.round(v * 10000) / 10000.0;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
