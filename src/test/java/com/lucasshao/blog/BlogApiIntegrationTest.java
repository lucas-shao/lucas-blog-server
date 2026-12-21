package com.lucasshao.blog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucasshao.blog.security.LoginRateLimiter;
import com.lucasshao.blog.upload.ImageValidatorTest;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BlogApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LoginRateLimiter loginRateLimiter;

    private Cookie csrfCookie;
    private String csrfToken;
    private MockHttpSession session;

    @BeforeEach
    void setUp() throws Exception {
        loginRateLimiter.clear();
        session = null;
        refreshCsrf();
    }

    @Test
    void healthAndOpenApiAndTimezoneEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.errors").doesNotExist());

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/articles']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/profile']").exists());

        mockMvc.perform(get("/api/v1/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.siteName").isNotEmpty())
                .andExpect(jsonPath("$.data.createdAt", containsString("+08:00")))
                .andExpect(jsonPath("$.data.socialLinks").isArray());
    }

    @Test
    void adminAuthCsrfSessionRateLimitAndLogout() throws Exception {
        mockMvc.perform(get("/api/v1/admin/articles"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(post("/api/v1/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"test-admin\",\"password\":\"TestAdminPass123!\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(loginRequest("test-admin", "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("账号或密码错误"));

        MvcResult login = mockMvc.perform(loginRequest("test-admin", "TestAdminPass123!"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("test-admin"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.data.lastLoginAt", containsString("+08:00")))
                .andReturn();
        session = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(session).isNotNull();
        refreshCsrf();

        mockMvc.perform(get("/api/v1/admin/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("test-admin"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());

        mockMvc.perform(withCsrf(post("/api/v1/admin/auth/logout")).session(session))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/auth/me").session(session))
                .andExpect(status().isUnauthorized());

        loginRateLimiter.clear();
        refreshCsrf();
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(loginRequest("test-admin", "bad"));
        }
        mockMvc.perform(loginRequest("test-admin", "TestAdminPass123!"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    @Test
    void articleLifecyclePublicFiltersP1AndTaxonomyGuards() throws Exception {
        loginAsAdmin();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String categoryId = read(adminGet("/api/v1/admin/categories")).path("data").get(0).path("id").asText();

        String tagId = read(adminPost("/api/v1/admin/tags", """
                {"name":"测试标签-%s","slug":"test-tag-%s"}
                """.formatted(suffix, suffix))).path("data").path("id").asText();

        String hiddenProjectId = read(adminPost("/api/v1/admin/projects", """
                {"name":"Hidden","slug":"hidden-%s","summary":"hidden project","status":"BUILDING","isVisible":false,"isFeatured":true,"techStack":["Java"]}
                """.formatted(suffix))).path("data").path("id").asText();

        String visibleProjectId = read(adminPost("/api/v1/admin/projects", """
                {"name":"lucas.shao Blog","slug":"lucas-blog-%s","summary":"personal blog","status":"LAUNCHED","isVisible":true,"isFeatured":true,"sortOrder":1,"techStack":["React","Spring Boot"]}
                """.formatted(suffix))).path("data").path("id").asText();

        mockMvc.perform(get("/api/v1/projects"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='%s')]".formatted(hiddenProjectId)).isEmpty())
                .andExpect(jsonPath("$.data[?(@.id=='%s')]".formatted(visibleProjectId)).isNotEmpty());

        String draftId = read(adminPost("/api/v1/admin/articles", "{\"title\":\"草稿标题\"}"))
                .path("data").path("id").asText();

        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + draftId + "/publish")).session(session))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        String firstSlug = "first-article-" + suffix;
        adminPut("/api/v1/admin/articles/" + draftId, """
                {
                  "title":"第一篇文章",
                  "slug":"%s",
                  "summary":"第一篇摘要",
                  "contentMarkdown":"## 开始\\n\\n这是一篇用于测试的正文，包含足够的中文内容。",
                  "categoryId":"%s",
                  "tagIds":["%s"],
                  "projectIds":["%s","%s"],
                  "isFeatured":true
                }
                """.formatted(firstSlug, categoryId, tagId, visibleProjectId, hiddenProjectId));

        JsonNode published = read(adminPost("/api/v1/admin/articles/" + draftId + "/publish", ""));
        String publishedAt = published.path("data").path("publishedAt").asText();
        assertThat(publishedAt).contains("+08:00");

        mockMvc.perform(get("/api/v1/articles/" + firstSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contentMarkdown").isNotEmpty())
                .andExpect(jsonPath("$.data.readingTimeMinutes").isNumber())
                .andExpect(jsonPath("$.data.projects", hasSize(1)))
                .andExpect(jsonPath("$.data.projects[0].id").value(visibleProjectId))
                .andExpect(jsonPath("$.data.publishedAt", containsString("+08:00")));

        mockMvc.perform(get("/api/v1/articles").param("category", "product-log").param("tag", "test-tag-" + suffix).param("project", "lucas-blog-" + suffix).param("featured", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].slug").value(firstSlug))
                .andExpect(jsonPath("$.data.items[0].contentMarkdown").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].readingTimeMinutes").isNumber())
                .andExpect(jsonPath("$.data.page").value(1));

        mockMvc.perform(get("/api/v1/articles").param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/articles").param("page", "99").param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)));

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].articleCount").isNumber());

        mockMvc.perform(get("/api/v1/tags"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.slug=='test-tag-%s')]".formatted(suffix)).isNotEmpty());

        mockMvc.perform(get("/api/v1/projects").param("featured", "true").param("limit", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].articleCount").value(1));

        String secondId = read(adminPost("/api/v1/admin/articles", "{\"title\":\"第二篇\"}")).path("data").path("id").asText();
        String secondSlug = "second-article-" + suffix;
        adminPut("/api/v1/admin/articles/" + secondId, """
                {
                  "title":"第二篇文章",
                  "slug":"%s",
                  "summary":"第二篇摘要",
                  "contentMarkdown":"第二篇正文内容，用于上一篇下一篇导航。",
                  "categoryId":"%s"
                }
                """.formatted(secondSlug, categoryId));
        adminPost("/api/v1/admin/articles/" + secondId + "/publish", "");

        mockMvc.perform(get("/api/v1/articles/" + secondSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.previousArticle.slug").value(firstSlug))
                .andExpect(jsonPath("$.data.nextArticle").value(nullValue()));

        mockMvc.perform(get("/api/v1/articles/" + firstSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextArticle.slug").value(secondSlug));

        mockMvc.perform(withCsrf(put("/api/v1/admin/articles/" + draftId)).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slug\":\"changed-after-publish\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        mockMvc.perform(withCsrf(put("/api/v1/admin/articles/" + draftId)).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OFFLINE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        String republishId = draftId;
        adminPost("/api/v1/admin/articles/" + republishId + "/offline", "");
        mockMvc.perform(get("/api/v1/articles/" + firstSlug))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        JsonNode republished = read(adminPost("/api/v1/admin/articles/" + republishId + "/publish", ""));
        assertThat(republished.path("data").path("publishedAt").asText()).isEqualTo(publishedAt);

        mockMvc.perform(withCsrf(delete("/api/v1/admin/articles/" + republishId)).session(session))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        mockMvc.perform(withCsrf(delete("/api/v1/admin/tags/" + tagId)).session(session))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_IN_USE"));

        mockMvc.perform(withCsrf(put("/api/v1/admin/categories/" + categoryId)).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"产品打造日志\",\"slug\":\"changed-category\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        String unusedTag = read(adminPost("/api/v1/admin/tags", """
                {"name":"未使用-%s","slug":"unused-%s"}
                """.formatted(suffix, suffix))).path("data").path("id").asText();
        mockMvc.perform(withCsrf(delete("/api/v1/admin/tags/" + unusedTag)).session(session))
                .andExpect(status().isOk());

        String neverPublished = read(adminPost("/api/v1/admin/articles", "{\"title\":\"可删除草稿\"}"))
                .path("data").path("id").asText();
        mockMvc.perform(withCsrf(delete("/api/v1/admin/articles/" + neverPublished)).session(session))
                .andExpect(status().isOk());

        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + secondId + "/offline")).session(session))
                .andExpect(status().isOk());
        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + secondId + "/offline")).session(session))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void profileUpdateUploadAndMarkdownSanitization() throws Exception {
        loginAsAdmin();

        JsonNode profile = read(adminGet("/api/v1/admin/profile"));
        String body = """
                {
                  "siteName":"lucas.shao",
                  "displayName":"卢卡斯少",
                  "tagline":"一人公司 × AI 产品实战",
                  "bio":"独立开发者",
                  "avatarUrl":null,
                  "aboutMarkdown":"关于我 <script>alert(1)</script> [x](javascript:alert(1))",
                  "seoDescription":"个人博客",
                  "socialLinks":[
                    {"platform":"GITHUB","label":"GitHub","value":"lucas-shao","url":"https://github.com/lucas-shao","isVisible":true,"sortOrder":10},
                    {"platform":"EMAIL","label":"邮箱","value":"contact@example.com","url":"mailto:contact@example.com","isVisible":false,"sortOrder":20}
                  ]
                }
                """;
        mockMvc.perform(withCsrf(put("/api/v1/admin/profile")).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.aboutMarkdown", not(containsString("<script"))))
                .andExpect(jsonPath("$.data.socialLinks", hasSize(2)));

        mockMvc.perform(get("/api/v1/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.socialLinks", hasSize(1)))
                .andExpect(jsonPath("$.data.socialLinks[0].platform").value("GITHUB"));

        MockMultipartFile png = new MockMultipartFile("file", "ok.png", "image/png", ImageValidatorTest.pngBytes());
        mockMvc.perform(withCsrf(multipart("/api/v1/admin/uploads/images").file(png)).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.url", containsString("/uploads/")))
                .andExpect(jsonPath("$.data.mimeType").value("image/png"))
                .andExpect(jsonPath("$.data.width").value(2));

        MockMultipartFile jpeg = new MockMultipartFile("file", "ok.jpg", "image/jpeg", ImageValidatorTest.jpegBytes());
        mockMvc.perform(withCsrf(multipart("/api/v1/admin/uploads/images").file(jpeg)).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mimeType").value("image/jpeg"));

        MockMultipartFile webp = new MockMultipartFile("file", "ok.webp", "image/webp", ImageValidatorTest.webpBytes());
        MvcResult webpUpload = mockMvc.perform(withCsrf(multipart("/api/v1/admin/uploads/images").file(webp)).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mimeType").value("image/webp"))
                .andExpect(jsonPath("$.data.url", containsString(".webp")))
                .andReturn();
        String webpUrl = read(webpUpload).path("data").path("url").asText();
        assertThat(webpUrl).startsWith("/uploads/");
        Path storedWebp = Path.of(System.getProperty("java.io.tmpdir"), "lucas-blog-test-uploads")
                .resolve(webpUrl.substring("/uploads/".length()));
        assertThat(storedWebp).exists();
        assertThat(Files.size(storedWebp)).isEqualTo(ImageValidatorTest.webpBytes().length);

        mockMvc.perform(get(webpUrl))
                .andExpect(status().isOk());

        byte[] huge = new byte[5 * 1024 * 1024 + 10];
        MockMultipartFile tooLarge = new MockMultipartFile("file", "big.png", "image/png", huge);
        mockMvc.perform(withCsrf(multipart("/api/v1/admin/uploads/images").file(tooLarge)).session(session))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));

        MockMultipartFile svg = new MockMultipartFile("file", "x.svg", "image/svg+xml", "<svg></svg>".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(withCsrf(multipart("/api/v1/admin/uploads/images").file(svg)).session(session))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_FILE_TYPE"));

        MockMultipartFile spoofed = new MockMultipartFile("file", "x.png", "image/png", "nope".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(withCsrf(multipart("/api/v1/admin/uploads/images").file(spoofed)).session(session))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_FILE_TYPE"));

        MockMultipartFile spoofedWebp = new MockMultipartFile("file", "x.webp", "image/webp", ImageValidatorTest.pngBytes());
        mockMvc.perform(withCsrf(multipart("/api/v1/admin/uploads/images").file(spoofedWebp)).session(session))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_FILE_TYPE"));

        byte[] wrongMagicWebp = ImageValidatorTest.webpBytes();
        wrongMagicWebp[8] = 'N';
        wrongMagicWebp[9] = 'O';
        wrongMagicWebp[10] = 'P';
        wrongMagicWebp[11] = 'E';
        MockMultipartFile badMagicWebp = new MockMultipartFile("file", "bad.webp", "image/webp", wrongMagicWebp);
        mockMvc.perform(withCsrf(multipart("/api/v1/admin/uploads/images").file(badMagicWebp)).session(session))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_FILE_TYPE"));

        String categoryId = read(adminGet("/api/v1/admin/categories")).path("data").get(0).path("id").asText();
        String articleId = read(adminPost("/api/v1/admin/articles", "{\"title\":\"XSS\"}")).path("data").path("id").asText();
        JsonNode saved = read(adminPut("/api/v1/admin/articles/" + articleId, """
                {"contentMarkdown":"Hello <script>alert(1)</script> [bad](javascript:alert(1))","categoryId":"%s"}
                """.formatted(categoryId)));
        assertThat(saved.path("data").path("contentMarkdown").asText()).doesNotContain("<script");
        assertThat(saved.path("data").path("contentMarkdown").asText()).doesNotContain("javascript:alert");

        mockMvc.perform(withCsrf(post("/api/v1/admin/articles")).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"dup\",\"slug\":\"dup-slug-check\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(withCsrf(post("/api/v1/admin/articles")).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"dup2\",\"slug\":\"dup-slug-check\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLUG_CONFLICT"));

        mockMvc.perform(get("/api/v1/admin/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andExpect(jsonPath("$.data.token").isNotEmpty());

        assertThat(profile.path("data").path("id").asText()).isNotBlank();
    }

    private void loginAsAdmin() throws Exception {
        MvcResult login = mockMvc.perform(loginRequest("test-admin", "TestAdminPass123!"))
                .andExpect(status().isOk())
                .andReturn();
        session = (MockHttpSession) login.getRequest().getSession(false);
        refreshCsrf();
    }

    private void refreshCsrf() throws Exception {
        MockHttpServletRequestBuilder builder = get("/api/v1/admin/auth/csrf");
        if (session != null) {
            builder.session(session);
        }
        MvcResult result = mockMvc.perform(builder).andExpect(status().isOk()).andReturn();
        csrfCookie = result.getResponse().getCookie("XSRF-TOKEN");
        csrfToken = objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("data").path("token").asText();
        if (session == null) {
            session = (MockHttpSession) result.getRequest().getSession(false);
        }
    }

    private MockHttpServletRequestBuilder loginRequest(String username, String password) {
        return withCsrf(post("/api/v1/admin/auth/login"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password));
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder) {
        if (csrfCookie != null) {
            builder.cookie(csrfCookie);
        }
        return builder.header("X-XSRF-TOKEN", csrfToken);
    }

    private MvcResult adminGet(String path) throws Exception {
        return mockMvc.perform(get(path).session(session)).andExpect(status().isOk()).andReturn();
    }

    private MvcResult adminPost(String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = withCsrf(post(path)).session(session);
        if (json != null && !json.isBlank()) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(builder).andExpect(status().is2xxSuccessful()).andReturn();
    }

    private MvcResult adminPut(String path, String json) throws Exception {
        return mockMvc.perform(withCsrf(put(path)).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andReturn();
    }

    private JsonNode read(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }
}
