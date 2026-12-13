package dev.itokey.securerag.rag;

import java.util.ArrayList;
import java.util.List;

/**
 * 按段落切块：段落合并到不超过 maxChars；单段过长时硬切。
 * 每个块开头带上文档标题和所属小节，检索时上下文更完整（例如“年终奖 · 绩效系数”）。
 */
public final class TextChunker {

    private TextChunker() { }

    public static List<String> split(String title, String markdown, int maxChars) {
        List<String> chunks = new ArrayList<>();
        String section = "";
        StringBuilder buf = new StringBuilder();

        for (String para : markdown.replace("\r\n", "\n").split("\n\\s*\n")) {
            String p = para.strip();
            if (p.isEmpty() || p.startsWith("# ")) continue;          // 一级标题就是文档标题
            if (p.startsWith("## ")) {                                // 新小节：先把缓冲区落盘
                flush(chunks, title, section, buf);
                String[] lines = p.split("\n", 2);
                section = lines[0].substring(3).strip();
                if (lines.length < 2) continue;
                p = lines[1].strip();
            }
            if (buf.length() > 0 && buf.length() + p.length() + 1 > maxChars) {
                flush(chunks, title, section, buf);
            }
            while (p.length() > maxChars) {                           // 超长段落硬切
                buf.append(p, 0, maxChars);
                flush(chunks, title, section, buf);
                p = p.substring(maxChars);
            }
            if (buf.length() > 0) buf.append('\n');
            buf.append(p);
        }
        flush(chunks, title, section, buf);
        return chunks;
    }

    private static void flush(List<String> chunks, String title, String section, StringBuilder buf) {
        if (buf.length() == 0) return;
        String header = section.isEmpty() ? "《" + title + "》" : "《" + title + "》" + section;
        chunks.add(header + "\n" + buf.toString().strip());
        buf.setLength(0);
    }
}
