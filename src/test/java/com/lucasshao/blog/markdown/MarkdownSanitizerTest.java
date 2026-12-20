package com.lucasshao.blog.markdown;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MarkdownSanitizerTest {

    private final MarkdownSanitizer sanitizer = new MarkdownSanitizer();

    @Test
    void stripsDangerousHtmlAndLinks() {
        String input = """
                Hello <script>alert(1)</script>
                <iframe src="https://evil.example"></iframe>
                <img src="x" onerror="alert(1)">
                [xss](javascript:alert(1))
                [vb](vbscript:msgbox)
                [data](data:text/html;base64,PHNjcmlwdD4=)
                Safe **markdown** and [ok](https://lucas.shao)
                """;
        String sanitized = sanitizer.sanitize(input);
        assertThat(sanitized).doesNotContain("<script");
        assertThat(sanitized).doesNotContain("alert(1)");
        assertThat(sanitized).doesNotContain("<iframe");
        assertThat(sanitized).doesNotContain("javascript:");
        assertThat(sanitized).contains("[xss](#)");
        assertThat(sanitizer.containsDangerousContent(sanitized)).isFalse();
        assertThat(sanitized).contains("Safe **markdown**");
        assertThat(sanitized).contains("https://lucas.shao");
    }
}
