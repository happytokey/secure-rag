package dev.itokey.securerag.nl2sql;

import dev.itokey.securerag.security.Role;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SqlGeneratorTest {

    @Test
    void extractsSqlFromMarkdownFence() {
        String raw = "好的：\n```sql\nSELECT 1\n```\n";
        assertThat(SqlGenerator.extractSql(raw)).isEqualTo("SELECT 1");
    }

    @Test
    void plainSqlIsTrimmed() {
        assertThat(SqlGenerator.extractSql("  SELECT name FROM crm_customer  ")).isEqualTo("SELECT name FROM crm_customer");
    }

    @Test
    void cannotAnswerReturnsNull() {
        assertThat(SqlGenerator.extractSql("CANNOT_ANSWER")).isNull();
        assertThat(SqlGenerator.extractSql("```\nCANNOT_ANSWER\n```")).isNull();
        assertThat(SqlGenerator.extractSql("   ")).isNull();
    }

    @Test
    void internSchemaHidesAmount() {
        SchemaCatalog catalog = new SchemaCatalog();
        assertThat(catalog.describe(DataPolicy.forRole(Role.INTERN))).doesNotContain("amount");
        assertThat(catalog.describe(DataPolicy.forRole(Role.SALES_MANAGER))).contains("amount NUMERIC");
    }
}
