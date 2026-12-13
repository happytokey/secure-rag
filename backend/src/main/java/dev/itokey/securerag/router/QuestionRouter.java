package dev.itokey.securerag.router;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 用 LLM 判断问题该走哪条链路。路由只决定“去哪查”，不决定“能不能查/能不能改”：
 * 三条链路各自在服务端判权，路由判错最多是答不上来，不会越权。
 * 输出不明确时默认走 RAG（只读）。
 */
@Component
public class QuestionRouter {

    static final String SYSTEM_PROMPT = """
            你是问题分类器，只输出一个单词：SQL、RAG 或 ACTION。
            SQL：查询或统计业务数据，例如客户、订单、销售额、数量、排名、区域对比。
            RAG：询问公司制度、流程、产品功能、规则、方案、政策、标准等文档内容。
            ACTION：要求修改数据，例如把某客户标记为已签约、更新客户跟进状态。
            示例：
            上季度销售额最高的3个客户 -> SQL
            出差住宿标准是多少 -> RAG
            新客户首单提成比例是多少 -> RAG
            把星辰实业020标记为已签约 -> ACTION
            客户鼎盛贸易012已经流失了，帮我更新一下 -> ACTION""";

    private final ChatClient chatClient;

    public QuestionRouter(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    public Route route(String question) {
        String raw = chatClient.prompt().system(SYSTEM_PROMPT).user(question).call().content();
        return parse(raw);
    }

    /** 只有恰好出现一个类别时才采用，否则默认 RAG。 */
    static Route parse(String raw) {
        if (raw == null) return Route.RAG;
        String s = raw.strip().toUpperCase(Locale.ROOT);
        Route found = null;
        for (Route r : Route.values()) {
            if (s.contains(r.name())) {
                if (found != null) return Route.RAG;
                found = r;
            }
        }
        return found == null ? Route.RAG : found;
    }
}
