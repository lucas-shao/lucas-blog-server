package com.lucasshao.blog.markdown;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ReadingTimeTest {

    @Test
    void emptyContentIsAtLeastOneMinute() {
        assertThat(ReadingTime.minutes(null)).isEqualTo(1);
        assertThat(ReadingTime.minutes("   ")).isEqualTo(1);
    }

    @Test
    void longerChineseArticleTakesMoreThanOneMinute() {
        String markdown = "产品实践".repeat(300);
        assertThat(ReadingTime.minutes(markdown)).isGreaterThan(1);
    }
}
