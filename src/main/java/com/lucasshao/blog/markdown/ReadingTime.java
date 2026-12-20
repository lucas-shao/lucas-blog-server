package com.lucasshao.blog.markdown;

import java.util.regex.Pattern;

public final class ReadingTime {

    private static final Pattern MARKDOWN_NOISE = Pattern.compile(
            "(?s)```.*?```|`[^`]*`|!\\[[^\\]]*\\]\\([^)]*\\)|\\[[^\\]]*\\]\\([^)]*\\)|[#>*_~\\-]+"
    );
    private static final Pattern CJK = Pattern.compile("[\\u3400-\\u9FFF]");
    private static final Pattern LATIN_WORD = Pattern.compile("[A-Za-z0-9]+");

    private ReadingTime() {
    }

    public static int minutes(String markdown) {
        if (markdown == null || markdown.isBlank()) {
            return 1;
        }
        String text = MARKDOWN_NOISE.matcher(markdown).replaceAll(" ");
        int cjk = 0;
        var cjkMatcher = CJK.matcher(text);
        while (cjkMatcher.find()) {
            cjk++;
        }
        int words = 0;
        var wordMatcher = LATIN_WORD.matcher(text);
        while (wordMatcher.find()) {
            words++;
        }
        double minutes = (cjk / 400.0) + (words / 200.0);
        return Math.max(1, (int) Math.ceil(minutes));
    }
}
