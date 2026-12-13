package dev.itokey.securerag.rag;

import dev.itokey.securerag.security.UserContext;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * 权限感知的混合检索：先按 ACL 过滤，再做「向量 + 关键词」检索，用 RRF 融合排序。
 *
 * 为什么“先过滤、后检索”：
 *  - 后过滤（先取 Top-K 再剔除越权片段）会导致低权限用户召回不足，
 *    而且越权内容已经进入应用内存，日志或调试输出一旦打印就会泄漏。
 *  - 这里把 ACL 条件直接写进两路检索的 WHERE，越权片段从头到尾不出数据库。
 *
 * HNSW 与过滤：pgvector 0.8+ 支持 iterative scan，过滤后结果不够时会继续扫描，
 * 避免“近邻都被过滤掉、返回 0 条”。低版本 pgvector 会忽略这个参数。
 */
@Component
public class AclRetriever {

    static final int CANDIDATES_PER_LEG = 40;   // 每一路候选数
    static final int RRF_K = 60;                // RRF 常数，业界常用 60

    private static final String ACL_WHERE = """
            c.security_level <= :maxLevel
            AND (c.dept_id IS NULL OR c.dept_id = :deptId OR :crossDept)""";

    static final String HYBRID_SQL = """
            WITH vec AS (
                SELECT c.id, row_number() OVER (ORDER BY c.embedding <=> CAST(:qvec AS vector)) AS rk
                FROM doc_chunk c
                WHERE %1$s AND c.embedding IS NOT NULL
                ORDER BY c.embedding <=> CAST(:qvec AS vector)
                LIMIT :cand
            ),
            kw AS (
                SELECT c.id, row_number() OVER (ORDER BY ts_rank(c.content_tsv, q) DESC) AS rk
                FROM doc_chunk c, plainto_tsquery('simple', :qtext) q
                WHERE %1$s AND c.content_tsv @@ q
                ORDER BY ts_rank(c.content_tsv, q) DESC
                LIMIT :cand
            ),
            fused AS (
                SELECT id, SUM(1.0 / (:rrfK + rk)) AS score
                FROM (SELECT * FROM vec UNION ALL SELECT * FROM kw) u
                GROUP BY id
            )
            SELECT c.id, c.doc_id, d.title, c.chunk_index, c.content,
                   c.security_level, c.dept_id, f.score,
                   (c.embedding <=> CAST(:qvec AS vector)) AS vdist,
                   EXISTS (SELECT 1 FROM kw WHERE kw.id = f.id) AS kw_hit
            FROM fused f
            JOIN doc_chunk c ON c.id = f.id
            JOIN doc d       ON d.id = c.doc_id
            WHERE %1$s
            ORDER BY f.score DESC
            LIMIT :topK""".formatted(ACL_WHERE);

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final EmbeddingModel embeddingModel;
    /** pgvector >= 0.8 才有 hnsw.iterative_scan；首次检索时按扩展版本探测并缓存。 */
    private volatile Boolean iterativeScanSupported;
    /**
     * 相关度门槛：余弦距离大于该值、且关键词未命中的片段直接丢弃。
     * 0.40 来自 bge-m3 实测（2026-12-11，6 个问题）：相关 0.19–0.28，不相关 0.47–0.65。
     * 样本很小，换 Embedding 模型或文档规模明显增加后需要重新标定。
     */
    private final double maxDistance;

    public AclRetriever(NamedParameterJdbcTemplate jdbc,
                        TransactionTemplate tx,
                        EmbeddingModel embeddingModel,
                        @Value("${securerag.rag.max-distance:0.40}") double maxDistance) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.embeddingModel = embeddingModel;
        this.maxDistance = maxDistance;
    }

    public List<RetrievedChunk> retrieve(String question, UserContext user, int topK) {
        DocAcl acl = DocAcl.of(user);
        float[] qvec = embeddingModel.embed(question);          // Spring AI 1.x：返回 float[]

        var params = new MapSqlParameterSource()
                .addValue("qvec", toPgVector(qvec))
                .addValue("qtext", question)
                .addValue("maxLevel", acl.maxSecurityLevel())
                .addValue("deptId", acl.deptId())
                .addValue("crossDept", acl.crossDept())
                .addValue("cand", CANDIDATES_PER_LEG)
                .addValue("rrfK", RRF_K)
                .addValue("topK", Math.min(Math.max(topK, 1), 20));

        List<RetrievedChunk> rows = tx.execute(status -> {
            if (supportsIterativeScan()) {
                jdbc.getJdbcTemplate().execute("SET LOCAL hnsw.iterative_scan = relaxed_order");
            }
            return jdbc.query(HYBRID_SQL, params, (rs, i) -> new RetrievedChunk(
                    rs.getLong("id"),
                    rs.getLong("doc_id"),
                    rs.getString("title"),
                    rs.getInt("chunk_index"),
                    rs.getString("content"),
                    rs.getInt("security_level"),
                    readNullableShort(rs, "dept_id"),
                    rs.getDouble("score"),
                    rs.getDouble("vdist"),
                    rs.getBoolean("kw_hit")));
        });

        // 纵深防御：应用层再校验一次，SQL 条件写错也不会把越权内容交给 LLM
        return rows.stream()
                .filter(r -> acl.allows(r.securityLevel(), r.deptId()))
                .filter(r -> isRelevant(r, maxDistance))
                .toList();
    }

    /** 关键词命中的片段一律保留；否则按向量距离判断。 */
    static boolean isRelevant(RetrievedChunk r, double maxDistance) {
        return r.keywordHit() || r.vectorDistance() <= maxDistance;
    }

    /**
     * 查询 pg_extension 中 vector 扩展的版本，>= 0.8 才设置 iterative_scan。
     * 低版本 PostgreSQL 会把 "hnsw" 当作保留前缀直接报错，而不是忽略未知参数。
     */
    boolean supportsIterativeScan() {
        Boolean cached = iterativeScanSupported;
        if (cached != null) return cached;
        String version = jdbc.getJdbcTemplate().query(
                "SELECT extversion FROM pg_extension WHERE extname = 'vector'",
                rs -> rs.next() ? rs.getString(1) : null);
        boolean ok = isAtLeast(version, 0, 8);
        iterativeScanSupported = ok;
        return ok;
    }

    static boolean isAtLeast(String version, int major, int minor) {
        if (version == null) return false;
        String[] p = version.split("\\.");
        try {
            int ma = Integer.parseInt(p[0]);
            int mi = p.length > 1 ? Integer.parseInt(p[1].replaceAll("\\D.*", "")) : 0;
            return ma > major || (ma == major && mi >= minor);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** dept_id 可为 NULL（全公司可见），用 wasNull 判断，避免依赖驱动对 Short 的 getObject 支持。 */
    private static Short readNullableShort(java.sql.ResultSet rs, String col) throws java.sql.SQLException {
        short v = rs.getShort(col);
        return rs.wasNull() ? null : v;
    }

    /** float[] → pgvector 文本格式 "[0.1,0.2,...]"。 */
    static String toPgVector(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}
