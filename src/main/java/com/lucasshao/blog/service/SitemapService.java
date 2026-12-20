package com.lucasshao.blog.service;

import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.config.BlogProperties;
import com.lucasshao.blog.domain.Article;
import com.lucasshao.blog.domain.ArticleStatus;
import com.lucasshao.blog.repo.ArticleRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SitemapService {

    private final ArticleRepository articleRepository;
    private final BlogProperties properties;

    public SitemapService(ArticleRepository articleRepository, BlogProperties properties) {
        this.articleRepository = articleRepository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public String renderXml() {
        String origin = properties.normalizedSiteOrigin();
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        appendUrl(xml, origin + "/", null);
        appendUrl(xml, origin + "/articles", null);
        appendUrl(xml, origin + "/projects", null);
        appendUrl(xml, origin + "/about", null);

        List<Article> articles = articleRepository.findByStatusAndSlugIsNotNullOrderByUpdatedAtDesc(ArticleStatus.PUBLISHED);
        for (Article article : articles) {
            if (article.getSlug() == null || article.getSlug().isBlank()) {
                continue;
            }
            LocalDateTime lastmod = article.getUpdatedAt() != null ? article.getUpdatedAt() : article.getPublishedAt();
            appendUrl(xml, origin + "/articles/" + article.getSlug(), lastmod);
        }
        xml.append("</urlset>\n");
        return xml.toString();
    }

    private void appendUrl(StringBuilder xml, String loc, LocalDateTime lastmod) {
        xml.append("  <url>\n");
        xml.append("    <loc>").append(escape(loc)).append("</loc>\n");
        if (lastmod != null) {
            xml.append("    <lastmod>").append(Times.ISO_OFFSET.format(Times.toOffset(lastmod))).append("</lastmod>\n");
        }
        xml.append("  </url>\n");
    }

    private String escape(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
