package com.lucasshao.blog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IndexNowIntegrationTest {

    private static final String KEY = "test-indexnow-key";
    private static HttpServer server;
    private static final AtomicInteger hits = new AtomicInteger();
    private static final AtomicReference<String> lastBody = new AtomicReference<>("");
    private static volatile CountDownLatch latch = new CountDownLatch(1);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void registerIndexNow(DynamicPropertyRegistry registry) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/indexnow", exchange -> {
            hits.incrementAndGet();
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] ok = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, ok.length);
            exchange.getResponseBody().write(ok);
            exchange.close();
            latch.countDown();
        });
        server.start();
        registry.add("blog.indexnow.key", () -> KEY);
        registry.add("blog.indexnow.endpoint",
                () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/indexnow");
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void servesKeyFileAndNotifiesOnPublishWithoutCallingRealIndexNow() throws Exception {
        mockMvc.perform(get("/" + KEY + ".txt"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().string(KEY));

        AdminSession admin = login();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String categoryId = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/admin/categories").session(admin.session())).andReturn()
                        .getResponse().getContentAsByteArray()
        ).path("data").get(0).path("id").asText();
        String slug = "indexnow-" + suffix;
        String id = createArticle(admin, "IndexNow文章");
        updateArticle(admin, id, slug, categoryId);

        latch = new CountDownLatch(1);
        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + id + "/publish"), admin).session(admin.session()))
                .andExpect(status().isOk());
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(hits.get()).isGreaterThanOrEqualTo(1);
        assertThat(lastBody.get()).contains(KEY);
        assertThat(lastBody.get()).contains("https://lucasshao.com/articles/" + slug);
        assertThat(lastBody.get()).contains("https://lucasshao.com/" + KEY + ".txt");
        assertThat(lastBody.get()).doesNotContain("api.indexnow.org");
    }

    @Test
    void publishStillSucceedsWhenIndexNowEndpointFails() throws Exception {
        AdminSession admin = login();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String categoryId = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/admin/categories").session(admin.session())).andReturn()
                        .getResponse().getContentAsByteArray()
        ).path("data").get(0).path("id").asText();
        String id = createArticle(admin, "IndexNow失败仍发布");
        updateArticle(admin, id, "indexnow-fail-" + suffix, categoryId);
        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + id + "/publish"), admin).session(admin.session()))
                .andExpect(status().isOk());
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
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        return body.path("data").path("id").asText();
    }

    private void updateArticle(AdminSession admin, String id, String slug, String categoryId) throws Exception {
        mockMvc.perform(withCsrf(put("/api/v1/admin/articles/" + id), admin)
                        .session(admin.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title":"indexnow article",
                                  "slug":"%s",
                                  "summary":"indexnow summary",
                                  "contentMarkdown":"indexnow body",
                                  "categoryId":"%s"
                                }
                                """.formatted(slug, categoryId)))
                .andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder, AdminSession admin) {
        return builder.cookie(admin.csrfCookie()).header("X-XSRF-TOKEN", admin.csrfToken());
    }

    private record AdminSession(MockHttpSession session, Cookie csrfCookie, String csrfToken) {
    }
}
