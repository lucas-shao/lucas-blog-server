package com.lucasshao.blog.service;

import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.config.BlogProperties;
import com.lucasshao.blog.domain.Article;
import com.lucasshao.blog.domain.ArticleStatus;
import com.lucasshao.blog.domain.SiteProfile;
import com.lucasshao.blog.repo.ArticleRepository;
import com.lucasshao.blog.repo.SiteProfileRepository;
import com.lucasshao.blog.seo.HtmlEscapes;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RssService {

    private static final DateTimeFormatter RFC_822 =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US);

    private final ArticleRepository articleRepository;
    private final SiteProfileRepository siteProfileRepository;
    private final BlogProperties properties;

    public RssService(
            ArticleRepository articleRepository,
            SiteProfileRepository siteProfileRepository,
            BlogProperties properties
    ) {
        this.articleRepository = articleRepository;
        this.siteProfileRepository = siteProfileRepository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public String renderXml() {
        String origin = properties.normalizedSiteOrigin();
        SiteProfile profile = siteProfileRepository.findAll().stream().findFirst().orElse(null);
        String title = profile == null || profile.getSiteName() == null ? "卢卡斯少" : profile.getSiteName();
        String description = profile == null || profile.getSeoDescription() == null
                ? "卢卡斯少个人博客与产品作品集"
                : profile.getSeoDescription();

        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\">\n");
        xml.append("  <channel>\n");
        xml.append("    <title>").append(HtmlEscapes.xml(title)).append("</title>\n");
        xml.append("    <link>").append(HtmlEscapes.xml(origin + "/")).append("</link>\n");
        xml.append("    <description>").append(HtmlEscapes.xml(description)).append("</description>\n");
        xml.append("    <language>zh-CN</language>\n");
        xml.append("    <atom:link href=\"").append(HtmlEscapes.xml(origin + "/rss.xml"))
                .append("\" rel=\"self\" type=\"application/rss+xml\" />\n");

        List<Article> articles = articleRepository.findByStatusAndSlugIsNotNullOrderByPublishedAtDescIdDesc(ArticleStatus.PUBLISHED);
        for (Article article : articles) {
            if (article.getSlug() == null || article.getSlug().isBlank()) {
                continue;
            }
            String link = origin + "/articles/" + article.getSlug();
            xml.append("    <item>\n");
            xml.append("      <title>").append(HtmlEscapes.xml(article.getTitle())).append("</title>\n");
            xml.append("      <link>").append(HtmlEscapes.xml(link)).append("</link>\n");
            xml.append("      <guid isPermaLink=\"true\">").append(HtmlEscapes.xml(link)).append("</guid>\n");
            if (article.getSummary() != null) {
                xml.append("      <description>").append(HtmlEscapes.xml(article.getSummary())).append("</description>\n");
            }
            if (article.getPublishedAt() != null) {
                OffsetDateTime published = Times.toOffset(article.getPublishedAt());
                xml.append("      <pubDate>").append(RFC_822.format(published)).append("</pubDate>\n");
            }
            xml.append("    </item>\n");
        }
        xml.append("  </channel>\n");
        xml.append("</rss>\n");
        return xml.toString();
    }
}
