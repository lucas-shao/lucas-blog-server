package com.lucasshao.blog.seo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HtmlEscapesTest {

    @Test
    void escapesHtmlAndJsonLdBreakouts() {
        assertThat(HtmlEscapes.text("<script>alert(1)</script>"))
                .isEqualTo("&lt;script&gt;alert(1)&lt;/script&gt;");
        assertThat(HtmlEscapes.jsonLd("{\"x\":\"</script><script>alert(1)</script>\"}"))
                .doesNotContain("</script>")
                .contains("\\u003c/script\\u003e");
    }
}
