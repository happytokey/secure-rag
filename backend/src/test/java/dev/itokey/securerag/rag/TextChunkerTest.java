package dev.itokey.securerag.rag;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TextChunkerTest {

    private static final String MD = """
            # 2026 年终奖分配方案

            ## 奖金池
            奖金池总额为 1,280 万元。

            ## 绩效系数
            - 绩效 S 级：3.0 倍月薪
            - 绩效 A 级：2.0 倍月薪
            """;

    @Test
    void splitsBySectionAndPrefixesTitle() {
        List<String> chunks = TextChunker.split("2026 年终奖分配方案", MD, 400);
        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0)).startsWith("《2026 年终奖分配方案》奖金池").contains("1,280 万元");
        assertThat(chunks.get(1)).startsWith("《2026 年终奖分配方案》绩效系数").contains("3.0 倍月薪");
    }

    @Test
    void neverExceedsMaxCharsInBody() {
        String longPara = "## 长段\n" + "字".repeat(1000);
        List<String> chunks = TextChunker.split("T", longPara, 300);
        assertThat(chunks).hasSize(4);   // 300 + 300 + 300 + 100
        chunks.forEach(c -> assertThat(c.substring(c.indexOf('\n') + 1).length()).isLessThanOrEqualTo(300));
    }

    @Test
    void handlesWindowsLineEndings() {
        List<String> chunks = TextChunker.split("T", "## A\r\n内容一\r\n\r\n## B\r\n内容二", 400);
        assertThat(chunks).hasSize(2);
    }
}
