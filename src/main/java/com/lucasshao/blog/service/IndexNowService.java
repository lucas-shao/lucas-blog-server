package com.lucasshao.blog.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucasshao.blog.config.BlogProperties;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class IndexNowService {

    private static final Logger log = LoggerFactory.getLogger(IndexNowService.class);

    private final BlogProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final ExecutorService executor;

    public IndexNowService(BlogProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "indexnow");
            thread.setDaemon(true);
            return thread;
        });
    }

    public boolean enabled() {
        return properties.getIndexNow().enabled();
    }

    public String configuredKey() {
        return properties.getIndexNow().normalizedKey();
    }

    public void notifyArticlePublished(String slug) {
        if (!enabled() || slug == null || slug.isBlank()) {
            return;
        }
        String url = properties.normalizedSiteOrigin() + "/articles/" + slug.trim();
        executor.execute(() -> submit(url));
    }

    void submit(String articleUrl) {
        if (!enabled()) {
            return;
        }
        try {
            String origin = properties.normalizedSiteOrigin();
            URI originUri = URI.create(origin);
            String host = originUri.getHost() == null ? "lucasshao.com" : originUri.getHost();
            String key = configuredKey();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("host", host);
            payload.put("key", key);
            payload.put("keyLocation", origin + "/" + key + ".txt");
            payload.put("urlList", List.of(articleUrl));
            String body = objectMapper.writeValueAsString(payload);
            String endpoint = properties.getIndexNow().getEndpoint();
            if (endpoint == null || endpoint.isBlank()) {
                endpoint = "https://api.indexnow.org/indexnow";
            }
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint.trim()))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 300) {
                log.warn("IndexNow submission failed status={} url={}", response.statusCode(), articleUrl);
            }
        } catch (Exception ex) {
            log.warn("IndexNow submission failed url={}", articleUrl, ex);
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
