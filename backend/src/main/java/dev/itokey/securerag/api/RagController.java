package dev.itokey.securerag.api;

import dev.itokey.securerag.audit.AuditLogger;
import dev.itokey.securerag.rag.AclRetriever;
import dev.itokey.securerag.rag.AnswerContextBuilder;
import dev.itokey.securerag.rag.DocIngestService;
import dev.itokey.securerag.rag.RetrievedChunk;
import dev.itokey.securerag.security.DemoUserService;
import dev.itokey.securerag.security.Role;
import dev.itokey.securerag.security.UserContext;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 演示接口（X-Demo-User 指定账号，⚠️ 接入 JWT 前仅限本地使用）：
 *   POST /api/admin/ingest  —— 仅 ADMIN，导入 seed-docs
 *   POST /api/rag           —— 权限内知识库问答
 */
@RestController
@RequestMapping("/api")
public class RagController {

    private final DemoUserService users;
    private final DocIngestService ingestService;
    private final AclRetriever retriever;
    private final ChatClient chatClient;
    private final AuditLogger audit;

    public RagController(DemoUserService users, DocIngestService ingestService, AclRetriever retriever,
                         ChatClient.Builder chatClientBuilder, AuditLogger audit) {
        this.users = users;
        this.ingestService = ingestService;
        this.retriever = retriever;
        this.chatClient = chatClientBuilder.build();
        this.audit = audit;
    }

    @PostMapping("/admin/ingest")
    public List<DocIngestService.DocResult> ingest(@RequestHeader("X-Demo-User") String username) {
        if (users.load(username).role() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有 ADMIN 可以导入文档");
        }
        return ingestService.ingestAll();
    }

    public record AskRequest(String question) { }

    public record Citation(int no, String docTitle, int chunkIndex, double score,
                           double vectorDistance, boolean keywordHit) { }

    public record RagResponse(String user, String status, String answer, List<Citation> citations) { }

    @PostMapping("/rag")
    public RagResponse ask(@RequestHeader("X-Demo-User") String username, @RequestBody AskRequest req) {
        long start = System.currentTimeMillis();
        UserContext user = users.load(username);
        String question = req.question() == null ? "" : req.question().strip();
        if (question.isEmpty() || question.length() > 500) {
            return new RagResponse(username, "BAD_REQUEST", "问题为空或超过 500 字", List.of());
        }

        List<RetrievedChunk> chunks = retriever.retrieve(question, user, 5);
        String context = AnswerContextBuilder.build(chunks);

        if (context == null) {
            // 没有可用片段：不调用 LLM，也不透露是否存在更高密级的文档
            audit.log(user.userId(), question, "RAG", "[]", null, false, "no visible chunks",
                    System.currentTimeMillis() - start);
            return new RagResponse(username, "NOT_FOUND", "在你有权限访问的资料中未找到相关内容。", List.of());
        }

        String answer = chatClient.prompt()
                .system(AnswerContextBuilder.SYSTEM_PROMPT + "\n\n资料片段：\n" + context)
                .user(question)
                .call()
                .content();

        List<Citation> citations = new java.util.ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            RetrievedChunk c = chunks.get(i);
            citations.add(new Citation(i + 1, c.docTitle(), c.chunkIndex() + 1, c.score(),
                    c.vectorDistance(), c.keywordHit()));
        }
        String hitDocs = chunks.stream()
                .map(c -> "{\"doc_id\":" + c.docId() + ",\"chunk_id\":" + c.chunkId() + "}")
                .collect(Collectors.joining(",", "[", "]"));
        audit.log(user.userId(), question, "RAG", hitDocs, null, false, null, System.currentTimeMillis() - start);

        return new RagResponse(username, "OK", answer, citations);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public RagResponse badUser(IllegalArgumentException e) {
        return new RagResponse(null, "BAD_REQUEST", e.getMessage(), List.of());
    }
}
