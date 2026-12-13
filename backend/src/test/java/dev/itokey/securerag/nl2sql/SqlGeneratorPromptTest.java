package dev.itokey.securerag.nl2sql;

import dev.itokey.securerag.security.Role;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** 提示词模板里的 % 必须写成 %%，否则 formatted() 会抛 UnknownFormatConversionException。 */
class SqlGeneratorPromptTest {

    @Test
    void promptTemplateFormatsWithoutError() {
        String prompt = SqlGenerator.buildSystemPrompt(LocalDate.of(2026, 12, 11),
                new SchemaCatalog().describe(DataPolicy.forRole(Role.SALES_MANAGER)));
        assertThat(prompt)
                .contains("name LIKE '%星辰实业%'")
                .contains("2026-12-11")
                .doesNotContain("%%");
    }
}
