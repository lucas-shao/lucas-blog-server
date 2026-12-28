package com.lucasshao.blog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucasshao.blog.repo.SiteProfileRepository;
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
class SitemapAndSeedIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SiteProfileRepository siteProfileRepository;

    @Test
    void seededSiteNameIsLucasBrand() {
        assertThat(siteProfileRepository.findAll())
                .isNotEmpty()
                .first()
                .extracting(profile -> profile.getSiteName())
                .isEqualTo("卢卡斯少");
    }

    @Test
    void sitemapIsPublicXmlAndListsOnlyPublishedArticles() throws Exception {
        Cookie csrfCookie;
        String csrfToken;
        MvcResult csrf = mockMvc.perform(get("/api/v1/admin/auth/csrf")).andExpect(status().isOk()).andReturn();
        csrfCookie = csrf.getResponse().getCookie("XSRF-TOKEN");
        csrfToken = objectMapper.readTree(csrf.getResponse().getContentAsByteArray()).path("data").path("token").asText();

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

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String categoryId = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/admin/categories").session(session)).andReturn()
                        .getResponse().getContentAsByteArray()
        ).path("data").get(0).path("id").asText();

        String publishedSlug = "sitemap-published-" + suffix;
        String draftSlug = "sitemap-draft-" + suffix;
        String offlineSlug = "sitemap-offline-" + suffix;

        String publishedId = createArticle(session, csrfCookie, csrfToken, "公开文章");
        updateArticle(session, csrfCookie, csrfToken, publishedId, publishedSlug, categoryId);
        publish(session, csrfCookie, csrfToken, publishedId);

        String draftId = createArticle(session, csrfCookie, csrfToken, "草稿文章");
        updateArticle(session, csrfCookie, csrfToken, draftId, draftSlug, categoryId);

        String offlineId = createArticle(session, csrfCookie, csrfToken, "下线文章");
        updateArticle(session, csrfCookie, csrfToken, offlineId, offlineSlug, categoryId);
        publish(session, csrfCookie, csrfToken, offlineId);
        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + offlineId + "/offline"), csrfCookie, csrfToken).session(session))
                .andExpect(status().isOk());

        MvcResult sitemap = mockMvc.perform(get("/sitemap.xml"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                .andExpect(content().string(containsString("http://www.sitemaps.org/schemas/sitemap/0.9")))
                .andReturn();

        String xml = sitemap.getResponse().getContentAsString();
        assertThat(xml).contains("<loc>https://lucasshao.com/</loc>");
        assertThat(xml).contains("<loc>https://lucasshao.com/articles</loc>");
        assertThat(xml).contains("<loc>https://lucasshao.com/showcase</loc>");
        assertThat(xml).doesNotContain("/projects");
        assertThat(sitemap.getResponse().getHeader("Cache-Control")).contains("max-age=300");
        assertThat(xml).contains("<loc>https://lucasshao.com/about</loc>");
        assertThat(xml).contains("<loc>https://lucasshao.com/articles/" + publishedSlug + "</loc>");
        assertThat(xml).contains("+08:00");
        assertThat(xml).doesNotContain(draftSlug);
        assertThat(xml).doesNotContain(offlineSlug);
        assertThat(xml).doesNotContain("/admin");
        assertThat(sitemap.getResponse().getContentType()).contains("application/xml");
    }

    private String createArticle(MockHttpSession session, Cookie csrfCookie, String csrfToken, String title) throws Exception {
        MvcResult result = mockMvc.perform(withCsrf(post("/api/v1/admin/articles"), csrfCookie, csrfToken)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        return body.path("data").path("id").asText();
    }

    private void updateArticle(
            MockHttpSession session,
            Cookie csrfCookie,
            String csrfToken,
            String id,
            String slug,
            String categoryId
    ) throws Exception {
        mockMvc.perform(withCsrf(put("/api/v1/admin/articles/" + id), csrfCookie, csrfToken)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title":"sitemap article",
                                  "slug":"%s",
                                  "summary":"sitemap summary",
                                  "contentMarkdown":"sitemap body",
                                  "categoryId":"%s"
                                }
                                """.formatted(slug, categoryId)))
                .andExpect(status().isOk());
    }

    private void publish(MockHttpSession session, Cookie csrfCookie, String csrfToken, String id) throws Exception {
        mockMvc.perform(withCsrf(post("/api/v1/admin/articles/" + id + "/publish"), csrfCookie, csrfToken).session(session))
                .andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder, Cookie csrfCookie, String csrfToken) {
        return builder.cookie(csrfCookie).header("X-XSRF-TOKEN", csrfToken);
    }
}
