package dev.itokey.securerag.rag;

/** 检索结果。docTitle + chunkIndex 用于回答中的引用溯源，并写入 audit_log.hit_docs。 */
public record RetrievedChunk(
        long chunkId,
        long docId,
        String docTitle,
        int chunkIndex,
        String content,
        int securityLevel,
        Short deptId,
        double score,
        double vectorDistance,   // 余弦距离 0~2，越小越相关
        boolean keywordHit) { }  // 关键词检索是否命中
