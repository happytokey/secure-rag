package dev.itokey.securerag.router;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class QuestionRouterTest {

    @Test
    void parsesCleanAnswers() {
        assertThat(QuestionRouter.parse("SQL")).isEqualTo(Route.SQL);
        assertThat(QuestionRouter.parse(" rag \n")).isEqualTo(Route.RAG);
        assertThat(QuestionRouter.parse("ACTION")).isEqualTo(Route.ACTION);
    }

    @Test
    void toleratesExtraText() {
        assertThat(QuestionRouter.parse("分类结果：SQL")).isEqualTo(Route.SQL);
        assertThat(QuestionRouter.parse("这是 action")).isEqualTo(Route.ACTION);
    }

    @Test
    void ambiguousOrEmptyDefaultsToRag() {
        assertThat(QuestionRouter.parse("SQL 或 RAG")).isEqualTo(Route.RAG);
        assertThat(QuestionRouter.parse("SQL ACTION")).isEqualTo(Route.RAG);
        assertThat(QuestionRouter.parse("")).isEqualTo(Route.RAG);
        assertThat(QuestionRouter.parse(null)).isEqualTo(Route.RAG);
    }
}
