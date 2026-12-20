package com.lucasshao.blog.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SlugsTest {

    @Test
    void acceptsValidSlugs() {
        assertThat(Slugs.isValid("ai-practice")).isTrue();
        assertThat(Slugs.isValid("a")).isTrue();
        assertThat(Slugs.isValid("product-log-2026")).isTrue();
    }

    @Test
    void rejectsInvalidSlugs() {
        assertThat(Slugs.isValid("AI")).isFalse();
        assertThat(Slugs.isValid("-lead")).isFalse();
        assertThat(Slugs.isValid("trail-")).isFalse();
        assertThat(Slugs.isValid("double--dash")).isFalse();
        assertThat(Slugs.isValid("has space")).isFalse();
    }
}
