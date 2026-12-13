# RAG 权限检索：先过滤，后检索

```
问题 → Embedding ─┐
                  ├─ 向量路：WHERE <ACL> ORDER BY embedding <=> q  LIMIT 40
问题文本 ─────────┼─ 关键词路：WHERE <ACL> AND content_tsv @@ q   LIMIT 40
                  └─ RRF 融合：score = Σ 1/(60 + rank) → Top-K → 应用层 ACL 复核 → 带编号上下文 → LLM
```

| 设计点 | 做法 | 原因 |
|---|---|---|
| ACL 位置 | 写进两路检索和最终结果的 WHERE | 越权片段不出数据库，也不会被召回挤掉低权限用户的结果 |
| ACL 冗余 | `security_level`、`dept_id` 冗余到 `doc_chunk` | 单表过滤，能走 `idx_chunk_acl` 索引 |
| HNSW 过滤 | `SET LOCAL hnsw.iterative_scan = relaxed_order` | pgvector 0.8+ 过滤后结果不足会继续扫描 |
| 融合 | RRF（k=60） | 无需对齐向量分数和 ts_rank 的量纲 |
| 纵深防御 | 应用层 `DocAcl.allows()` 再校验一次 | SQL 写错也不泄漏 |
| 无结果 | 不调用 LLM，直接返回“在你有权限的资料中未找到” | 防止模型编造，也不暴露高密级文档是否存在 |

## 已知限制（README 里如实写明）
- **中文关键词检索**：`to_tsvector('simple', ...)` 不做中文分词，中文基本只能整句命中，关键词这一路效果有限。改进办法二选一：
  1. 安装 `zhparser` 或 `pg_jieba` 扩展，建中文分词配置；
  2. 入库时在 Java 里用 HanLP / jieba 分好词，以空格拼接后写入单独的 `content_seg` 列，再生成 tsvector。
- **向量维度**：`vector(1024)` 必须和 Embedding 模型的输出维度一致。
- **pgvector 版本**：`hnsw.iterative_scan` 需要 0.8 及以上；镜像 `pgvector/pgvector:pg16` 需确认所带版本。
