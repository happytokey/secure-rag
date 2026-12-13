package dev.itokey.securerag.rag;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用 bge-m3 实测距离做回归（2026-12-11，修复 dept_id 导入 bug 并重新导入后，sales_wang 身份）：
 * 相关问题 0.19–0.28，不相关问题 0.47–0.65，门槛 0.40 两侧各留约 0.07–0.12 余量。
 */
class RelevanceThresholdTest {

    private static final double THRESHOLD = 0.40;

    private static RetrievedChunk chunk(double distance, boolean keywordHit) {
        return new RetrievedChunk(1L, 1L, "t", 0, "c", 1, null, 0.01, distance, keywordHit);
    }

    @Test
    void measuredRelevantQueriesAreKept() {
        assertThat(AclRetriever.isRelevant(chunk(0.1901, false), THRESHOLD)).isTrue();   // 新客户首单提成比例
        assertThat(AclRetriever.isRelevant(chunk(0.2234, false), THRESHOLD)).isTrue();   // 一线城市出差住宿上限多少
        assertThat(AclRetriever.isRelevant(chunk(0.2793, false), THRESHOLD)).isTrue();   // P1故障多久响应
    }

    @Test
    void measuredIrrelevantQueriesAreDropped() {
        assertThat(AclRetriever.isRelevant(chunk(0.4688, false), THRESHOLD)).isFalse();  // 年终奖（sales_wang 无权）
        assertThat(AclRetriever.isRelevant(chunk(0.5472, false), THRESHOLD)).isFalse();  // 今天午饭吃什么
        assertThat(AclRetriever.isRelevant(chunk(0.6446, false), THRESHOLD)).isFalse();  // 火星上的天气怎么样
    }

    @Test
    void keywordHitOverridesDistance() {
        assertThat(AclRetriever.isRelevant(chunk(0.70, true), THRESHOLD)).isTrue();
    }
}
