package dev.itokey.securerag.rag;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * 把 doc 表登记的文档（正文在 classpath:seed-docs/）切块、向量化，写入 doc_chunk。
 * - ACL（dept_id / security_level）从 doc 表复制到每个 chunk，检索时单表过滤
 * - 按文档幂等：先删该文档旧 chunk 再写入，可以反复执行
 */
@Service
public class DocIngestService {

    static final int MAX_CHARS = 400;
    static final int EMBED_BATCH = 10;        // 部分 Embedding 服务单次最多 10 条
    static final int EXPECTED_DIM = 1024;     // 与 V1__schema.sql 中 vector(1024) 一致

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final EmbeddingModel embeddingModel;

    public DocIngestService(JdbcTemplate jdbc, TransactionTemplate tx, EmbeddingModel embeddingModel) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.embeddingModel = embeddingModel;
    }

    record DocMeta(long id, String title, String sourceFile, Short deptId, int securityLevel) { }

    public record DocResult(String title, int chunks, String error) { }

    public List<DocResult> ingestAll() {
        List<DocMeta> docs = jdbc.query(
                "SELECT id, title, source_file, dept_id, security_level FROM doc ORDER BY id",
                (rs, i) -> {
                    // wasNull() 只反映“最近一次读取”的列，必须紧跟在 getShort("dept_id") 之后调用
                    short deptRaw = rs.getShort("dept_id");
                    Short dept = rs.wasNull() ? null : deptRaw;
                    return new DocMeta(rs.getLong("id"), rs.getString("title"), rs.getString("source_file"),
                            dept, rs.getInt("security_level"));
                });

        List<DocResult> results = new ArrayList<>();
        for (DocMeta doc : docs) {
            try {
                results.add(new DocResult(doc.title(), ingest(doc), null));
            } catch (Exception e) {
                results.add(new DocResult(doc.title(), 0, e.getMessage()));
            }
        }
        return results;
    }

    int ingest(DocMeta doc) throws IOException {
        var resource = new ClassPathResource("seed-docs/" + doc.sourceFile());
        if (!resource.exists()) {
            throw new IOException("找不到正文文件 seed-docs/" + doc.sourceFile());
        }
        String text = resource.getContentAsString(StandardCharsets.UTF_8);
        List<String> chunks = TextChunker.split(doc.title(), text, MAX_CHARS);

        // 先在事务外完成向量化（网络调用慢），再在一个短事务里写库
        List<float[]> vectors = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i += EMBED_BATCH) {
            List<float[]> batch = embeddingModel.embed(chunks.subList(i, Math.min(i + EMBED_BATCH, chunks.size())));
            for (float[] v : batch) {
                if (v.length != EXPECTED_DIM) {
                    throw new IllegalStateException("Embedding 维度为 " + v.length
                            + "，与表结构 vector(" + EXPECTED_DIM + ") 不一致，请换模型或修改 V1 迁移");
                }
            }
            vectors.addAll(batch);
        }

        tx.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM doc_chunk WHERE doc_id = ?", doc.id());
            for (int i = 0; i < chunks.size(); i++) {
                jdbc.update("""
                        INSERT INTO doc_chunk (doc_id, chunk_index, content, embedding, dept_id, security_level)
                        VALUES (?, ?, ?, CAST(? AS vector), ?, ?)""",
                        doc.id(), i, chunks.get(i), AclRetriever.toPgVector(vectors.get(i)),
                        new SqlParameterValue(Types.SMALLINT, doc.deptId()), doc.securityLevel());
            }
        });
        return chunks.size();
    }
}
