package com.lucasshao.blog.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.config.BlogProperties;
import com.lucasshao.blog.domain.Article;
import com.lucasshao.blog.domain.ArticleStatus;
import com.lucasshao.blog.domain.Project;
import com.lucasshao.blog.domain.SiteProfile;
import com.lucasshao.blog.domain.Tag;
import com.lucasshao.blog.repo.ArticleRepository;
import com.lucasshao.blog.repo.ProjectRepository;
import com.lucasshao.blog.repo.SiteProfileRepository;
import com.lucasshao.blog.seo.HtmlEscapes;
import com.lucasshao.blog.seo.SeoPage;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SeoHtmlService {

    private static final String PERSON_NAME = "卢卡斯少";
    private static final String PERSON_ALTERNATE_NAME = "Lucas Shao";

    private final BlogProperties properties;
    private final SpaIndexService spaIndexService;
    private final SiteProfileRepository siteProfileRepository;
    private final ArticleRepository articleRepository;
    private final ProjectRepository projectRepository;
    private final ObjectMapper objectMapper;

    public SeoHtmlService(
            BlogProperties properties,
            SpaIndexService spaIndexService,
            SiteProfileRepository siteProfileRepository,
            ArticleRepository articleRepository,
            ProjectRepository projectRepository,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.spaIndexService = spaIndexService;
        this.siteProfileRepository = siteProfileRepository;
        this.articleRepository = articleRepository;
        this.projectRepository = projectRepository;
        this.objectMapper = objectMapper;
    }

    public boolean shouldRenderHtml(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String method = request.getMethod();
        if (method != null && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            return false;
        }
        String path = request.getRequestURI() == null ? "" : request.getRequestURI();
        if (path.startsWith("/api/")
                || path.startsWith("/uploads/")
                || path.startsWith("/actuator")
                || path.startsWith("/v3/")
                || path.startsWith("/swagger-ui")
                || path.equals("/sitemap.xml")
                || path.equals("/rss.xml")) {
            return false;
        }
        String accept = request.getHeader("Accept");
        if (accept != null
                && accept.toLowerCase(Locale.ROOT).contains("application/json")
                && !accept.toLowerCase(Locale.ROOT).contains("text/html")) {
            return false;
        }
        return true;
    }

    @Transactional(readOnly = true)
    public SeoPage home() {
        SiteProfile profile = profile();
        String origin = origin();
        String title = siteName(profile);
        String description = seoDescription(profile);
        String canonical = origin + "/";
        List<Article> latest = latestArticles(8);
        StringBuilder body = new StringBuilder();
        body.append("<main>");
        body.append("<h1>").append(HtmlEscapes.text(title)).append("</h1>");
        body.append("<p>").append(HtmlEscapes.text(description)).append("</p>");
        if (profile.getTagline() != null && !profile.getTagline().isBlank()) {
            body.append("<p>").append(HtmlEscapes.text(profile.getTagline())).append("</p>");
        }
        body.append("<nav><a href=\"/articles\">文章</a> · <a href=\"/showcase\">作品</a> · <a href=\"/about\">关于</a></nav>");
        appendArticleList(body, latest);
        body.append("</main>");
        return page(200, title, description, canonical, "website", origin + "/og-default.png",
                websiteJsonLd(profile, origin), body.toString(), false, List.of());
    }

    @Transactional(readOnly = true)
    public SeoPage articles() {
        SiteProfile profile = profile();
        String origin = origin();
        String title = "文章 · " + siteName(profile);
        String description = "阅读" + siteName(profile) + "的已发布文章。";
        String canonical = origin + "/articles";
        List<Article> articles = latestArticles(20);
        StringBuilder body = new StringBuilder();
        body.append("<main>");
        body.append("<h1>文章</h1>");
        body.append("<p>").append(HtmlEscapes.text(description)).append("</p>");
        appendArticleList(body, articles);
        body.append("</main>");
        Map<String, Object> collection = new LinkedHashMap<>();
        collection.put("@type", "CollectionPage");
        collection.put("name", title);
        collection.put("url", canonical);
        collection.put("description", description);
        Map<String, Object> blog = new LinkedHashMap<>();
        blog.put("@type", "Blog");
        blog.put("name", siteName(profile));
        blog.put("url", origin + "/");
        blog.put("description", seoDescription(profile));
        return page(200, title, description, canonical, "website", origin + "/og-default.png",
                graph(collection, blog), body.toString(), false, List.of());
    }

    @Transactional(readOnly = true)
    public SeoPage article(String slug) {
        Article article = articleRepository.findWithGraphBySlugAndStatus(slug, ArticleStatus.PUBLISHED).orElse(null);
        if (article == null || article.getSlug() == null || article.getSlug().isBlank()) {
            return missingArticle();
        }
        SiteProfile profile = profile();
        String origin = origin();
        String title = article.getTitle() + " · " + siteName(profile);
        String description = firstNonBlank(article.getSummary(), excerpt(article.getContentMarkdown(), 160), seoDescription(profile));
        String canonical = origin + "/articles/" + article.getSlug();
        String image = absoluteUrl(origin, firstNonBlank(article.getCoverUrl(), "/og-default.png"));
        StringBuilder body = new StringBuilder();
        body.append("<main>");
        body.append("<h1>").append(HtmlEscapes.text(article.getTitle())).append("</h1>");
        if (article.getSummary() != null && !article.getSummary().isBlank()) {
            body.append("<p>").append(HtmlEscapes.text(article.getSummary())).append("</p>");
        }
        String excerpt = excerpt(article.getContentMarkdown(), 400);
        if (!excerpt.isBlank()) {
            body.append("<p>").append(HtmlEscapes.text(excerpt)).append("</p>");
        }
        body.append("<p><a href=\"/articles\">返回文章列表</a></p>");
        body.append("</main>");

        Map<String, Object> posting = new LinkedHashMap<>();
        posting.put("@type", "BlogPosting");
        posting.put("headline", article.getTitle());
        posting.put("description", description);
        posting.put("url", canonical);
        posting.put("mainEntityOfPage", canonical);
        posting.put("image", image);
        posting.put("inLanguage", "zh-CN");
        if (article.getPublishedAt() != null) {
            posting.put("datePublished", Times.ISO_OFFSET.format(Times.toOffset(article.getPublishedAt())));
        }
        if (article.getUpdatedAt() != null) {
            posting.put("dateModified", Times.ISO_OFFSET.format(Times.toOffset(article.getUpdatedAt())));
        }
        Map<String, Object> author = new LinkedHashMap<>();
        author.put("@type", "Person");
        author.put("name", PERSON_NAME);
        author.put("alternateName", PERSON_ALTERNATE_NAME);
        posting.put("author", author);
        if (article.getTags() != null && !article.getTags().isEmpty()) {
            posting.put("keywords", article.getTags().stream().map(Tag::getName).toList());
        }

        Map<String, Object> breadcrumbs = new LinkedHashMap<>();
        breadcrumbs.put("@type", "BreadcrumbList");
        breadcrumbs.put("itemListElement", List.of(
                breadcrumb(1, "首页", origin + "/"),
                breadcrumb(2, "文章", origin + "/articles"),
                breadcrumb(3, article.getTitle(), canonical)
        ));

        List<String> extraHead = new ArrayList<>();
        extraHead.add(metaProperty("og:type", "article"));
        extraHead.add(metaProperty("article:author", PERSON_NAME));
        if (article.getPublishedAt() != null) {
            extraHead.add(metaProperty("article:published_time", Times.ISO_OFFSET.format(Times.toOffset(article.getPublishedAt()))));
        }
        if (article.getUpdatedAt() != null) {
            extraHead.add(metaProperty("article:modified_time", Times.ISO_OFFSET.format(Times.toOffset(article.getUpdatedAt()))));
        }
        if (article.getTags() != null) {
            for (Tag tag : article.getTags()) {
                extraHead.add(metaProperty("article:tag", tag.getName()));
            }
        }
        return page(200, title, description, canonical, "article", image, graph(posting, breadcrumbs),
                body.toString(), false, extraHead);
    }

    @Transactional(readOnly = true)
    public SeoPage showcase() {
        SiteProfile profile = profile();
        String origin = origin();
        String title = "作品 · " + siteName(profile);
        String description = siteName(profile) + "的产品作品集。";
        String canonical = origin + "/showcase";
        List<Project> projects = projectRepository.findByVisibleTrueOrderBySortOrderAscCreatedAtDesc();
        StringBuilder body = new StringBuilder();
        body.append("<main>");
        body.append("<h1>作品</h1>");
        body.append("<p>").append(HtmlEscapes.text(description)).append("</p>");
        if (!projects.isEmpty()) {
            body.append("<ul>");
            for (Project project : projects) {
                body.append("<li><strong>").append(HtmlEscapes.text(project.getName())).append("</strong>");
                if (project.getSummary() != null && !project.getSummary().isBlank()) {
                    body.append(" — ").append(HtmlEscapes.text(project.getSummary()));
                }
                body.append("</li>");
            }
            body.append("</ul>");
        }
        body.append("</main>");
        Map<String, Object> collection = new LinkedHashMap<>();
        collection.put("@type", "CollectionPage");
        collection.put("name", title);
        collection.put("url", canonical);
        collection.put("description", description);
        return page(200, title, description, canonical, "website", origin + "/og-default.png",
                graph(collection), body.toString(), false, List.of());
    }

    @Transactional(readOnly = true)
    public SeoPage about() {
        SiteProfile profile = profile();
        String origin = origin();
        String title = "关于 · " + siteName(profile);
        String description = firstNonBlank(profile.getBio(), seoDescription(profile));
        String canonical = origin + "/about";
        StringBuilder body = new StringBuilder();
        body.append("<main>");
        body.append("<h1>关于").append(HtmlEscapes.text(siteName(profile))).append("</h1>");
        body.append("<p>").append(HtmlEscapes.text(description)).append("</p>");
        String aboutExcerpt = excerpt(profile.getAboutMarkdown(), 400);
        if (!aboutExcerpt.isBlank()) {
            body.append("<p>").append(HtmlEscapes.text(aboutExcerpt)).append("</p>");
        }
        body.append("</main>");
        Map<String, Object> profilePage = new LinkedHashMap<>();
        profilePage.put("@type", "ProfilePage");
        profilePage.put("name", title);
        profilePage.put("url", canonical);
        profilePage.put("description", description);
        return page(200, title, description, canonical, "website", origin + "/og-default.png",
                graph(profilePage, person(origin)), body.toString(), false, List.of());
    }

    @Transactional(readOnly = true)
    public SeoPage adminShell() {
        String html = inject(spaIndexService.loadIndexHtml(), siteName(profile()), seoDescription(profile()),
                origin() + "/admin", "website", origin() + "/og-default.png", "",
                "<main><p>管理后台</p></main>", true, List.of());
        return new SeoPage(200, html, true);
    }

    @Transactional(readOnly = true)
    public SeoPage notFound() {
        SiteProfile profile = profile();
        String origin = origin();
        String title = "页面不存在 · " + siteName(profile);
        String description = "请求的页面不存在。";
        String html = inject(spaIndexService.loadIndexHtml(), title, description, origin + "/404",
                "website", origin + "/og-default.png", "",
                "<main><h1>页面不存在</h1><p>请求的页面不存在。</p><p><a href=\"/\">返回首页</a></p></main>",
                true, List.of());
        return new SeoPage(404, html, true);
    }

    private SeoPage missingArticle() {
        return notFound();
    }

    private SeoPage page(
            int status,
            String title,
            String description,
            String canonical,
            String ogType,
            String image,
            String jsonLd,
            String bodyHtml,
            boolean noIndex,
            List<String> extraHead
    ) {
        String html = inject(spaIndexService.loadIndexHtml(), title, description, canonical, ogType, image, jsonLd, bodyHtml, noIndex, extraHead);
        return new SeoPage(status, html, noIndex);
    }

    private String inject(
            String indexHtml,
            String title,
            String description,
            String canonical,
            String ogType,
            String image,
            String jsonLd,
            String bodyHtml,
            boolean noIndex,
            List<String> extraHead
    ) {
        String html = indexHtml == null || indexHtml.isBlank() ? spaIndexService.fallbackHtml() : indexHtml;
        html = TITLE_TAG.matcher(html).replaceAll("");
        html = DESCRIPTION_META.matcher(html).replaceAll("");
        html = ROBOTS_META.matcher(html).replaceAll("");
        html = CANONICAL_LINK.matcher(html).replaceAll("");
        html = OG_META.matcher(html).replaceAll("");
        html = ARTICLE_META.matcher(html).replaceAll("");
        html = TWITTER_META.matcher(html).replaceAll("");
        html = JSON_LD.matcher(html).replaceAll("");

        StringBuilder head = new StringBuilder();
        head.append("<title>").append(HtmlEscapes.text(title)).append("</title>");
        head.append(metaName("description", description));
        head.append("<link rel=\"canonical\" href=\"").append(HtmlEscapes.text(canonical)).append("\" />");
        if (noIndex) {
            head.append(metaName("robots", "noindex, nofollow"));
        }
        head.append(metaProperty("og:site_name", PERSON_NAME));
        head.append(metaProperty("og:locale", "zh_CN"));
        head.append(metaProperty("og:type", ogType));
        head.append(metaProperty("og:title", title));
        head.append(metaProperty("og:description", description));
        head.append(metaProperty("og:url", canonical));
        head.append(metaProperty("og:image", image));
        head.append(metaName("twitter:card", "summary_large_image"));
        head.append(metaName("twitter:title", title));
        head.append(metaName("twitter:description", description));
        head.append(metaName("twitter:image", image));
        if (extraHead != null) {
            for (String snippet : extraHead) {
                if (snippet != null && !snippet.isBlank() && !snippet.contains("og:type")) {
                    head.append(snippet);
                }
            }
        }
        if (jsonLd != null && !jsonLd.isBlank()) {
            head.append("<script type=\"application/ld+json\">")
                    .append(HtmlEscapes.jsonLd(jsonLd))
                    .append("</script>");
        }

        if (HEAD_CLOSE.matcher(html).find()) {
            html = HEAD_CLOSE.matcher(html).replaceFirst(Matcher.quoteReplacement(head + "</head>"));
        } else {
            html = head + html;
        }
        Matcher root = ROOT_DIV.matcher(html);
        if (root.find()) {
            html = root.replaceFirst(Matcher.quoteReplacement(root.group(1) + (bodyHtml == null ? "" : bodyHtml) + root.group(3)));
        } else if (BODY_CLOSE.matcher(html).find()) {
            html = BODY_CLOSE.matcher(html).replaceFirst(Matcher.quoteReplacement("<div id=\"root\">" + (bodyHtml == null ? "" : bodyHtml) + "</div></body>"));
        } else {
            html = html + "<div id=\"root\">" + (bodyHtml == null ? "" : bodyHtml) + "</div>";
        }
        return html;
    }

    private String websiteJsonLd(SiteProfile profile, String origin) {
        Map<String, Object> website = new LinkedHashMap<>();
        website.put("@type", "WebSite");
        website.put("name", siteName(profile));
        website.put("url", origin + "/");
        website.put("description", seoDescription(profile));
        website.put("inLanguage", "zh-CN");
        return graph(website, person(origin));
    }

    private Map<String, Object> person(String origin) {
        Map<String, Object> person = new LinkedHashMap<>();
        person.put("@type", "Person");
        person.put("name", PERSON_NAME);
        person.put("alternateName", PERSON_ALTERNATE_NAME);
        person.put("url", origin + "/");
        return person;
    }

    private Map<String, Object> breadcrumb(int position, String name, String item) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("@type", "ListItem");
        entry.put("position", position);
        entry.put("name", name);
        entry.put("item", item);
        return entry;
    }

    @SafeVarargs
    private String graph(Map<String, Object>... nodes) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("@context", "https://schema.org");
            payload.put("@graph", List.of(nodes));
            return objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private void appendArticleList(StringBuilder body, List<Article> articles) {
        if (articles.isEmpty()) {
            return;
        }
        body.append("<ul>");
        for (Article article : articles) {
            body.append("<li><a href=\"/articles/")
                    .append(HtmlEscapes.text(article.getSlug()))
                    .append("\">")
                    .append(HtmlEscapes.text(article.getTitle()))
                    .append("</a>");
            if (article.getSummary() != null && !article.getSummary().isBlank()) {
                body.append(" — ").append(HtmlEscapes.text(article.getSummary()));
            }
            body.append("</li>");
        }
        body.append("</ul>");
    }

    private List<Article> latestArticles(int limit) {
        return articleRepository.findByStatusAndSlugIsNotNullOrderByPublishedAtDescIdDesc(ArticleStatus.PUBLISHED)
                .stream()
                .limit(limit)
                .toList();
    }

    private SiteProfile profile() {
        List<SiteProfile> profiles = siteProfileRepository.findAll();
        if (!profiles.isEmpty()) {
            return profiles.getFirst();
        }
        SiteProfile fallback = new SiteProfile();
        fallback.setSiteName(PERSON_NAME);
        fallback.setDisplayName(PERSON_NAME);
        fallback.setTagline("");
        fallback.setBio("");
        fallback.setAboutMarkdown("");
        fallback.setSeoDescription("卢卡斯少个人博客与产品作品集，记录 AI 产品从想法到上线的全过程。");
        return fallback;
    }

    private String origin() {
        return properties.normalizedSiteOrigin();
    }

    private String siteName(SiteProfile profile) {
        return firstNonBlank(profile.getSiteName(), PERSON_NAME);
    }

    private String seoDescription(SiteProfile profile) {
        return firstNonBlank(profile.getSeoDescription(), "卢卡斯少个人博客与产品作品集，记录 AI 产品从想法到上线的全过程。");
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private String excerpt(String markdown, int maxChars) {
        if (markdown == null || markdown.isBlank()) {
            return "";
        }
        String text = markdown
                .replaceAll("(?s)```.*?```", " ")
                .replaceAll("`[^`]*`", " ")
                .replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", " ")
                .replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1")
                .replaceAll("[#>*_~\\-]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (text.length() <= maxChars) {
            return text;
        }
        return text.substring(0, maxChars).trim() + "…";
    }

    private String absoluteUrl(String origin, String url) {
        if (url == null || url.isBlank()) {
            return origin + "/og-default.png";
        }
        String trimmed = url.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        if (!trimmed.startsWith("/")) {
            trimmed = "/" + trimmed;
        }
        return origin + trimmed;
    }

    private String metaProperty(String property, String content) {
        return "<meta property=\"" + HtmlEscapes.text(property) + "\" content=\"" + HtmlEscapes.text(content) + "\" />";
    }

    private String metaName(String name, String content) {
        return "<meta name=\"" + HtmlEscapes.text(name) + "\" content=\"" + HtmlEscapes.text(content) + "\" />";
    }

    private static final Pattern TITLE_TAG = Pattern.compile("(?is)<title\\b[^>]*>.*?</title>");
    private static final Pattern DESCRIPTION_META = Pattern.compile("(?is)<meta\\b[^>]*name=[\"']description[\"'][^>]*/?>");
    private static final Pattern ROBOTS_META = Pattern.compile("(?is)<meta\\b[^>]*name=[\"']robots[\"'][^>]*/?>");
    private static final Pattern CANONICAL_LINK = Pattern.compile("(?is)<link\\b[^>]*rel=[\"']canonical[\"'][^>]*/?>");
    private static final Pattern OG_META = Pattern.compile("(?is)<meta\\b[^>]*property=[\"']og:[^\"']+[\"'][^>]*/?>");
    private static final Pattern ARTICLE_META = Pattern.compile("(?is)<meta\\b[^>]*property=[\"']article:[^\"']+[\"'][^>]*/?>");
    private static final Pattern TWITTER_META = Pattern.compile("(?is)<meta\\b[^>]*name=[\"']twitter:[^\"']+[\"'][^>]*/?>");
    private static final Pattern JSON_LD = Pattern.compile("(?is)<script\\b[^>]*type=[\"']application/ld\\+json[\"'][^>]*>.*?</script>");
    private static final Pattern HEAD_CLOSE = Pattern.compile("(?i)</head>");
    private static final Pattern BODY_CLOSE = Pattern.compile("(?i)</body>");
    private static final Pattern ROOT_DIV = Pattern.compile("(?is)(<div\\b[^>]*\\bid=[\"']root[\"'][^>]*>)(.*?)(</div>)");
}
