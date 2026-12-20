package com.lucasshao.blog.markdown;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;

@Component
public class MarkdownSanitizer {

    private static final Pattern SCRIPT_BLOCK = Pattern.compile("(?is)<script\\b[^>]*>.*?</script>");
    private static final Pattern IFRAME_BLOCK = Pattern.compile("(?is)<iframe\\b[^>]*>.*?</iframe>");
    private static final Pattern HTML_TAG = Pattern.compile("(?is)<[^>]+>");
    private static final Pattern MARKDOWN_LINK = Pattern.compile("(!?\\[[^\\]]*\\]\\()([^)\\s]+)(\\))");
    private static final Pattern DANGEROUS_PROTOCOL = Pattern.compile(
            "(?i)(javascript|vbscript|data\\s*:\\s*text/html)\\s*:"
    );
    private static final Pattern EVENT_HANDLER = Pattern.compile("(?i)\\son[a-z]+\\s*=");

    public String sanitize(String markdown) {
        if (markdown == null) {
            return null;
        }
        String withoutBlocks = IFRAME_BLOCK.matcher(SCRIPT_BLOCK.matcher(markdown).replaceAll("")).replaceAll("");
        String withoutDangerousHtml = stripDangerousHtml(withoutBlocks);
        String withoutHandlers = EVENT_HANDLER.matcher(withoutDangerousHtml).replaceAll(" data-removed=");
        String withoutLinks = sanitizeMarkdownLinks(withoutHandlers);
        return DANGEROUS_PROTOCOL.matcher(withoutLinks).replaceAll("#");
    }

    public boolean containsDangerousContent(String markdown) {
        if (markdown == null || markdown.isBlank()) {
            return false;
        }
        String lower = markdown.toLowerCase(Locale.ROOT);
        return lower.contains("<script")
                || lower.contains("<iframe")
                || lower.contains("javascript:")
                || lower.contains("vbscript:")
                || lower.contains("data:text/html")
                || EVENT_HANDLER.matcher(markdown).find();
    }

    private String stripDangerousHtml(String markdown) {
        Matcher matcher = HTML_TAG.matcher(markdown);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String tag = matcher.group();
            String cleaned = Jsoup.clean(tag, "", Safelist.none(), new Document.OutputSettings().prettyPrint(false));
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(cleaned));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private String sanitizeMarkdownLinks(String markdown) {
        Matcher matcher = MARKDOWN_LINK.matcher(markdown);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String url = matcher.group(2).trim();
            String safeUrl = isDangerousUrl(url) ? "#" : url;
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(matcher.group(1) + safeUrl + matcher.group(3)));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private boolean isDangerousUrl(String url) {
        String normalized = url.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        return DANGEROUS_PROTOCOL.matcher(normalized).find()
                || normalized.startsWith("javascript:")
                || normalized.startsWith("vbscript:")
                || normalized.startsWith("data:text/html");
    }
}
