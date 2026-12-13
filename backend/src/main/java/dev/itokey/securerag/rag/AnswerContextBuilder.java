package dev.itokey.securerag.rag;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * 把检索片段拼成带编号的上下文，要求 LLM 只依据片段回答并标注 [1][2]。
 * 没有可用片段时直接返回 null，由上层回复“未找到或无权访问”，不让 LLM 自由发挥。
 */
public final class AnswerContextBuilder {

    private AnswerContextBuilder() { }

    public static String build(List<RetrievedChunk> chunks) {
        if (chunks.isEmpty()) return null;
        return IntStream.range(0, chunks.size())
                .mapToObj(i -> {
                    RetrievedChunk c = chunks.get(i);
                    return "[%d] 《%s》第%d段\n%s".formatted(i + 1, c.docTitle(), c.chunkIndex() + 1, c.content());
                })
                .collect(Collectors.joining("\n\n"));
    }

    public static final String SYSTEM_PROMPT = """
            你是星河贸易公司的内部知识助手。
            只能依据下面编号的资料片段回答，每个结论后用 [编号] 标注来源。
            如果资料中没有答案，回答：“在你有权限访问的资料中未找到相关内容。”
            不要猜测，也不要提及你看不到的资料是否存在。""";
}
