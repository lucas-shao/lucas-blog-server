package com.lucasshao.blog.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BlogPropertiesTest {

    @Test
    void stripsTrailingSlashFromSiteOrigin() {
        BlogProperties properties = new BlogProperties();
        properties.setSiteOrigin("https://lucasshao.com/");
        assertThat(properties.normalizedSiteOrigin()).isEqualTo("https://lucasshao.com");
    }
}
