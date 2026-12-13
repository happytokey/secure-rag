package dev.itokey.securerag.nl2sql;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自然语言 → 只读 SQL。LLM 只负责“翻译”，权限由 SecureSqlExecutor 负责。
 * 生成结果一律当作不可信输入：先提取 SQL，再交给 SqlGuard 校验。
 */
@Component
public class SqlGenerator {

    static final String CANNOT_ANSWER = "CANNOT_ANSWER";

    private static final String SYSTEM_PROMPT = """
            你是 PostgreSQL 专家，把用户的问题翻译成一条只读 SQL。
            规则：
            1. 只输出一条 SELECT（可以用 WITH），不要解释，不要分号以外的多余内容。
            2. 只能使用下面给出的表和列；不要加 schema 前缀；不要写注释。
            3. 不需要考虑权限过滤，系统会自动处理。
            4. 金额汇总用 SUM(amount)，“销售额”默认排除 status = 'REFUNDED'。
            5. 今天是 %s；“上季度”“本月”等时间按今天推算成具体日期范围。
            6. 结果列使用有意义的英文别名；排行类问题加 ORDER BY 和 LIMIT。
            7. 用户提到的客户名称通常不完整（如“星辰实业020”对应“星辰实业有限公司020”），
               按名称查找时用 LIKE 模糊匹配关键部分，例如 name LIKE '%%星辰实业%%' AND name LIKE '%%020%%'，不要用 = 精确匹配。
            8. 如果问题无法用这些表回答，或需要的列不存在，只输出：CANNOT_ANSWER

            可用表结构：
            %s""";

    private static final Pattern FENCE = Pattern.compile("```(?:sql)?\\s*(.*?)```",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private final ChatClient chatClient;
    private final SchemaCatalog schemaCatalog;

    public SqlGenerator(ChatClient.Builder builder, SchemaCatalog schemaCatalog) {
        this.chatClient = builder.build();
        this.schemaCatalog = schemaCatalog;
    }

    /** @return 提取后的 SQL；无法回答时返回 null */
    public String generate(String question, DataPolicy policy) {
        String system = buildSystemPrompt(LocalDate.now(), schemaCatalog.describe(policy));
        String raw = chatClient.prompt()
                .system(system)
                .user(question)
                .call()
                .content();
        return extractSql(raw);
    }

    /** 单独抽出来便于测试：模板里的字面量 % 必须写成 %%。 */
    static String buildSystemPrompt(LocalDate today, String schema) {
        return SYSTEM_PROMPT.formatted(today, schema);
    }

    /** 去掉 ```sql 代码块、首尾空白；识别 CANNOT_ANSWER。 */
    static String extractSql(String raw) {
        if (raw == null) return null;
        String s = raw.strip();
        Matcher m = FENCE.matcher(s);
        if (m.find()) {
            s = m.group(1).strip();
        }
        if (s.isEmpty() || s.toUpperCase().contains(CANNOT_ANSWER)) {
            return null;
        }
        return s;
    }
}
