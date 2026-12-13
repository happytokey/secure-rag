package dev.itokey.securerag.api;

import dev.itokey.securerag.action.CustomerActionService;
import dev.itokey.securerag.action.CustomerActionTools;
import dev.itokey.securerag.audit.AuditLogger;
import dev.itokey.securerag.nl2sql.DataPolicy;
import dev.itokey.securerag.nl2sql.SecureSqlExecutor;
import dev.itokey.securerag.nl2sql.SqlGenerator;
import dev.itokey.securerag.nl2sql.SqlRejectedException;
import dev.itokey.securerag.rag.AclRetriever;
import dev.itokey.securerag.rag.AnswerContextBuilder;
import dev.itokey.securerag.rag.RetrievedChunk;
import dev.itokey.securerag.router.QuestionRouter;
import dev.itokey.securerag.router.Route;
import dev.itokey.securerag.security.DemoUserService;
import dev.itokey.securerag.security.UserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 统一入口 POST /api/chat：路由到 NL2SQL / RAG / ACTION。
 * - SQL 链路 CANNOT_ANSWER 时自动退回 RAG
 * - ACTION 链路：大模型通过 Function Calling 只能“起草”，返回 pendingAction 由用户确认
 * ⚠️ X-Demo-User 仅用于本地演示，接入 JWT 前不要部署到公网。
 */
@RestController
@RequestMapping("/api")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    static final String ACTION_PROMPT = """
            你是星河贸易 CRM 助手，可以帮用户修改客户跟进状态。
            1. 用户给出客户名称时，先调用 findCustomers 查到客户 ID。
            2. 只找到一个匹配客户时，调用 draftUpdateFollowStatus 起草操作；找到多个时列出来让用户确认，不要猜。
            3. 你不能直接修改数据，只能起草。起草后提醒用户在下方点击「确认执行」。
            4. 状态映射：新客户=NEW，跟进中=FOLLOWING，已签约=SIGNED，已流失=LOST。
            5. 工具返回无权限或找不到客户时，如实告诉用户，不要编造。""";

    private final DemoUserService users;
    private final QuestionRouter router;
    private final SqlGenerator sqlGenerator;
    private final SecureSqlExecutor sqlExecutor;
    private final AclRetriever retriever;
    private final CustomerActionService actionService;
    private final ChatClient chatClient;
    private final AuditLogger audit;

    public ChatController(DemoUserService users, QuestionRouter router, SqlGenerator sqlGenerator,
                          SecureSqlExecutor sqlExecutor, AclRetriever retriever,
                          CustomerActionService actionService,
                          ChatClient.Builder chatClientBuilder, AuditLogger audit) {
        this.users = users;
        this.router = router;
        this.sqlGenerator = sqlGenerator;
        this.sqlExecutor = sqlExecutor;
        this.retriever = retriever;
        this.actionService = actionService;
        this.chatClient = chatClientBuilder.build();
        this.audit = audit;
    }

    public record ChatRequest(String question) { }

    public record Citation(int no, String docTitle, int chunkIndex) { }

    public record ChatResponse(String user, String route, String status, String answer,
                               String generatedSql, String executedSql,
                               List<Map<String, Object>> rows, List<Citation> citations,
                               CustomerActionService.PendingAction pendingAction) {

        static ChatResponse error(String user, String status, String msg) {
            return new ChatResponse(user, null, status, msg, null, null, List.of(), List.of(), null);
        }

        static ChatResponse sql(String user, String status, String answer, String gen, String exec,
                                List<Map<String, Object>> rows) {
            return new ChatResponse(user, "SQL", status, answer, gen, exec, rows, List.of(), null);
        }
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestHeader("X-Demo-User") String username, @RequestBody ChatRequest req) {
        long start = System.currentTimeMillis();
        UserContext user = users.load(username);
        String q = req.question() == null ? "" : req.question().strip();
        if (q.isEmpty() || q.length() > 500) {
            return ChatResponse.error(username, "BAD_REQUEST", "问题为空或超过 500 字");
        }

        Route route = router.route(q);
        if (route == Route.ACTION) {
            return answerByAction(user, q, start);
        }
        if (route == Route.SQL) {
            ChatResponse sql = answerBySql(user, q, start);
            if (!"CANNOT_ANSWER".equals(sql.status())) {
                return sql;
            }
        }
        return answerByRag(user, q, start, route == Route.SQL ? "SQL→RAG" : "RAG");
    }

    // ---------------------------------------------------------------- ACTION

    private ChatResponse answerByAction(UserContext user, String q, long start) {
        CustomerActionTools tools = new CustomerActionTools(actionService, user);
        String reply = chatClient.prompt()
                .system(ACTION_PROMPT)
                .user(q)
                .tools(tools)
                .call()
                .content();

        CustomerActionService.PendingAction drafted = tools.drafted();
        String status = drafted != null ? "PENDING_CONFIRM" : "NO_ACTION";
        String details = drafted != null
                ? AuditLogger.jsonObject("step", "起草", "action_id", drafted.id().toString(),
                        "preview", drafted.preview(), "status", drafted.status(),
                        "expires_at", String.valueOf(drafted.expiresAt()))
                : AuditLogger.jsonObject("step", "未起草", "llm_reply", reply == null ? null
                        : (reply.length() > 300 ? reply.substring(0, 300) + "…" : reply));
        audit.log(user.userId(), q, "ACTION", details, null, false,
                drafted != null ? "drafted " + drafted.id() : "no draft",
                System.currentTimeMillis() - start);
        return new ChatResponse(user.username(), "ACTION", status, reply,
                null, null, List.of(), List.of(), drafted);
    }

    // ---------------------------------------------------------------- SQL

    private ChatResponse answerBySql(UserContext user, String q, long start) {
        String generated = null;
        try {
            generated = sqlGenerator.generate(q, DataPolicy.forRole(user.role()));
            if (generated == null) {
                return ChatResponse.sql(user.username(), "CANNOT_ANSWER", null, null, null, List.of());
            }
            SecureSqlExecutor.QueryResult r = sqlExecutor.execute(generated, user);
            audit.log(user.userId(), q, "SQL", null, r.executedSql(), false, null,
                    System.currentTimeMillis() - start);
            return ChatResponse.sql(user.username(), "OK", "共 " + r.rows().size() + " 行",
                    generated, r.executedSql(), r.rows());
        } catch (SqlRejectedException e) {
            audit.log(user.userId(), q, "DENY", null, generated, true, e.getMessage(),
                    System.currentTimeMillis() - start);
            return ChatResponse.sql(user.username(), "REJECTED", e.getMessage(), generated, null, List.of());
        } catch (DataAccessException e) {
            audit.log(user.userId(), q, "SQL", null, generated, true, "执行失败",
                    System.currentTimeMillis() - start);
            return ChatResponse.sql(user.username(), "SQL_ERROR", "查询执行失败", generated, null, List.of());
        }
    }

    // ---------------------------------------------------------------- RAG

    private ChatResponse answerByRag(UserContext user, String q, long start, String routeLabel) {
        List<RetrievedChunk> chunks = retriever.retrieve(q, user, 5);
        String context = AnswerContextBuilder.build(chunks);
        if (context == null) {
            audit.log(user.userId(), q, "RAG", "[]", null, false, "no visible chunks",
                    System.currentTimeMillis() - start);
            return new ChatResponse(user.username(), routeLabel, "NOT_FOUND",
                    "在你有权限访问的资料中未找到相关内容。", null, null, List.of(), List.of(), null);
        }
        String answer = chatClient.prompt()
                .system(AnswerContextBuilder.SYSTEM_PROMPT + "\n\n资料片段：\n" + context)
                .user(q).call().content();

        List<Citation> citations = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            citations.add(new Citation(i + 1, chunks.get(i).docTitle(), chunks.get(i).chunkIndex() + 1));
        }
        String hitDocs = chunks.stream()
                .map(c -> "{\"doc_id\":" + c.docId() + ",\"chunk_id\":" + c.chunkId() + "}")
                .collect(Collectors.joining(",", "[", "]"));
        audit.log(user.userId(), q, "RAG", hitDocs, null, false, null, System.currentTimeMillis() - start);
        return new ChatResponse(user.username(), routeLabel, "OK", answer, null, null, List.of(), citations, null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ChatResponse badUser(IllegalArgumentException e) {
        return ChatResponse.error(null, "BAD_REQUEST", e.getMessage());
    }

    /** 大模型接口出错（如 DeepSeek 返回 5xx、超时）：返回明确状态，前端不会一直转圈。 */
    @ExceptionHandler({org.springframework.ai.retry.TransientAiException.class,
                       org.springframework.ai.retry.NonTransientAiException.class,
                       org.springframework.web.client.ResourceAccessException.class})
    public ChatResponse aiUnavailable(RuntimeException e) {
        log.warn("[SecureRAG] AI service error: {}", e.getMessage());
        return ChatResponse.error(null, "AI_UNAVAILABLE", "大模型服务暂时不可用，请稍后重试");
    }
}
