package com.lucasshao.blog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SeoHtmlAndRssIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void publicPagesInjectSeoAndUnknownPathsReturnHttp404() throws Exception {
        AdminSession admin = login();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String categoryId = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/admin/categories").session(admin.session())).andReturn()
                        .getResponse().getContentAsByteArray()
        ).path("data").get(0).path("id").asText();

        String publishedSlug = "seo-published-" + suffix;
        String draftSlug = "seo-draft-" + suffix;
        String xssSlug = "seo-xss-" + suffix;

        String publishedId = createArticle(admin, "公开SEO文章");
        updateArticle(admin, publishedId, publishedSlug, categoryId, "公开SEO文章", "公开摘要", "正文第一段用于抓取。");
        publish(admin, publishedId);

        String draftId = createArticle(admin, "草稿SEO文章");
        updateArticle(admin, draftId, draftSlug, categoryId, "草稿SEO文章", "草稿摘要", "草稿正文");

        String xssId = createArticle(admin, "xss");
        updateArticle(admin, xssId, xssSlug, categoryId, "<script>alert(1)</script>", "summary </script><script>alert(1)</script>", "body");
        publish(admin, xssId);

        String siteName = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/profile")).andExpect(status().isOk()).andReturn()
                        .getResponse().getContentAsByteArray()
        ).path("data").path("siteName").asText();

        MvcResult home = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(header().string("Cache-Control", containsString("no-cache")))
                .andReturn();
        String homeHtml = home.getResponse().getContentAsString();
        assertThat(homeHtml).contains("<title>" + siteName + "</title>");
        assertThat(homeHtml).contains("rel=\"canonical\"");
        assertThat(homeHtml).contains("https://lucasshao.com/");
        assertThat(homeHtml).contains("og:site_name");
        assertThat(homeHtml).contains("og:locale");
        assertThat(homeHtml).contains("zh_CN");
        assertThat(homeHtml).contains("og:type");
        assertThat(homeHtml).contains("summary_large_image");
        assertThat(homeHtml).contains("application/ld+json");
        assertThat(homeHtml).contains("WebSite");
        assertThat(homeHtml).contains("Person");
        assertThat(homeHtml).contains("卢卡斯少");
        assertThat(homeHtml).contains("Lucas Shao");
        assertThat(homeHtml).contains("id=\"root\"");
        assertThat(homeHtml).contains("/articles/" + publishedSlug);
        assertThat(homeHtml).doesNotContain(draftSlug);

        MvcResult articles = mockMvc.perform(get("/articles").param("tag", "ignored"))
                .andExpect(status().isOk())
                .andReturn();
        String articlesHtml = articles.getResponse().getContentAsString();
        assertThat(articlesHtml).contains("https://lucasshao.com/articles");
        assertThat(articlesHtml).doesNotContain("canonical\" href=\"https://lucasshao.com/articles?tag=");
        assertThat(articlesHtml).contains("CollectionPage");
        assertThat(articlesHtml).contains("/articles/" + publishedSlug);

        MvcResult article = mockMvc.perform(get("/articles/" + publishedSlug))
                .andExpect(status().isOk())
                .andReturn();
        String articleHtml = article.getResponse().getContentAsString();
        assertThat(articleHtml).contains("<h1>公开SEO文章</h1>");
        assertThat(articleHtml).contains("https://lucasshao.com/articles/" + publishedSlug);
        assertThat(articleHtml).contains("og:type");
        assertThat(articleHtml).contains("article");
        assertThat(articleHtml).contains("article:published_time");
        assertThat(articleHtml).contains("article:modified_time");
        assertThat(articleHtml).contains("BlogPosting");
        assertThat(articleHtml).contains("BreadcrumbList");
        assertThat(articleHtml).contains("+08:00");

        mockMvc.perform(get("/articles/" + draftSlug))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("noindex, nofollow")))
                .andExpect(content().string(containsString("https://lucasshao.com/404")));

        mockMvc.perform(get("/articles/missing-" + suffix))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("noindex, nofollow")));

        MvcResult xss = mockMvc.perform(get("/articles/" + xssSlug)).andExpect(status().isOk()).andReturn();
        String xssHtml = xss.getResponse().getContentAsString();
        assertThat(xssHtml).doesNotContain("<script>alert(1)</script>");
        assertThat(xssHtml).contains("&lt;script&gt;alert(1)&lt;/script&gt;");
        assertThat(xssHtml).doesNotContain("</script><script>alert(1)</script>");

        mockMvc.perform(get("/showcase"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("https://lucasshao.com/showcase")))
                .andExpect(content().string(containsString("CollectionPage")));

        mockMvc.perform(get("/about"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("https://lucasshao.com/about")))
                .andExpect(content().string(containsString("ProfilePage")))
                .andExpect(content().string(containsString("Lucas Shao")));

        mockMvc.perform(get("/404"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("noindex, nofollow")));
        mockMvc.perform(get("/projects"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("id=\"root\"")));
        mockMvc.perform(get("/non-existent-seo-audit-404-check"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("noindex, nofollow")));

        mockMvc.perform(get("/admin"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", containsString("noindex")))
                .andExpect(content().string(containsString("id=\"root\"")));
        mockMvc.perform(get("/admin/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"root\"")));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UP"));
        mockMvc.perform(get("/api/v1/does-not-exist-seo"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(get("/sitemap.xml"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML));
    }

    @Test
    void rssListsOnlyPublishedArticles() throws Exception {
        AdminSession admin = login();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String categoryId = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/admin/categories").session(admin.session())).andReturn()
                        .getResponse().getContentAsByteArray()
        ).path("data").get(0).path("id").asText();

        String publishedSlug = "rss-published-" + suffix;
        String draftSlug = "rss-draft-" + suffix;
        String offlineSlug = "rss-offline-" + suffix;

        String publishedId = createArticle(admin, "RSS公开文章");
        updateArticle(admin, publishedId, publishedSlug, categoryId, "RSS公开文章", "rss summary", "rss body");
        publish(admin, publishedId);

        String draftId = createArticle(admin, "RSS草稿");
        updateArticle(admin, draftId, draftSlug, categoryId, "RSS草稿", "draft summary", "draft body");

        String offlineId = createArticle(admin, "RSS下线");
        updateArticle(admin, offlineId, offlineSlug, categoryId, "RSS下线", "offline summary", "offline body");
        publish(admin, offlineId);
        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + offlineId + "/offline"), admin).session(admin.session()))
                .andExpect(status().isOk());

        MvcResult rss = mockMvc.perform(get("/rss.xml"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/rss+xml"))
                .andReturn();
        String xml = rss.getResponse().getContentAsString();
        assertThat(rss.getResponse().getContentType()).contains("application/rss+xml");
        assertThat(xml).contains("<rss version=\"2.0\"");
        assertThat(xml).contains("<language>zh-CN</language>");
        assertThat(xml).contains("rel=\"self\"");
        assertThat(xml).contains("https://lucasshao.com/rss.xml");
        assertThat(xml).contains("https://lucasshao.com/articles/" + publishedSlug);
        assertThat(xml).doesNotContain(draftSlug);
        assertThat(xml).doesNotContain(offlineSlug);
        assertThat(xml).contains("+0800");
    }

    @Test
    void indexNowIsSilentWhenKeyIsNotConfigured() throws Exception {
        mockMvc.perform(get("/not-a-configured-indexnow-key.txt"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("noindex, nofollow")));
    }

    private AdminSession login() throws Exception {
        MvcResult csrf = mockMvc.perform(get("/api/v1/admin/auth/csrf")).andExpect(status().isOk()).andReturn();
        Cookie csrfCookie = csrf.getResponse().getCookie("XSRF-TOKEN");
        String csrfToken = objectMapper.readTree(csrf.getResponse().getContentAsByteArray()).path("data").path("token").asText();
        MvcResult login = mockMvc.perform(post("/api/v1/admin/auth/login")
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"test-admin\",\"password\":\"TestAdminPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        csrf = mockMvc.perform(get("/api/v1/admin/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        csrfCookie = csrf.getResponse().getCookie("XSRF-TOKEN");
        csrfToken = objectMapper.readTree(csrf.getResponse().getContentAsByteArray()).path("data").path("token").asText();
        return new AdminSession(session, csrfCookie, csrfToken);
    }

    private String createArticle(AdminSession admin, String title) throws Exception {
        MvcResult result = mockMvc.perform(withCsrf(post("/api/v1/admin/articles"), admin)
                        .session(admin.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title.replace("\"", "\\\"") + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        return body.path("data").path("id").asText();
    }

    private void updateArticle(
            AdminSession admin,
            String id,
            String slug,
            String categoryId,
            String title,
            String summary,
            String markdown
    ) throws Exception {
        String payload = objectMapper.writeValueAsString(new ArticleWrite(title, slug, summary, markdown, categoryId));
        mockMvc.perform(withCsrf(put("/api/v1/admin/articles/" + id), admin)
                        .session(admin.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk());
    }

    private void publish(AdminSession admin, String id) throws Exception {
        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + id + "/publish"), admin).session(admin.session()))
                .andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder, AdminSession admin) {
        return builder.cookie(admin.csrfCookie()).header("X-XSRF-TOKEN", admin.csrfToken());
    }

    private record AdminSession(MockHttpSession session, Cookie csrfCookie, String csrfToken) {
    }

    private record ArticleWrite(String title, String slug, String summary, String contentMarkdown, String categoryId) {
    }
}
