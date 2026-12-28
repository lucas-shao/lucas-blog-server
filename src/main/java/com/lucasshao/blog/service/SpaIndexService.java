package com.lucasshao.blog.service;

import com.lucasshao.blog.config.BlogProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class SpaIndexService {

    private static final Logger log = LoggerFactory.getLogger(SpaIndexService.class);

    private final BlogProperties properties;
    private final HttpClient httpClient;
    private final String fallbackHtml;
    private volatile Cached cached;

    public SpaIndexService(BlogProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.fallbackHtml = loadFallback();
    }

    public String loadIndexHtml() {
        long now = System.currentTimeMillis();
        Cached current = cached;
        if (current != null && current.expiresAtMillis() > now) {
            return current.html();
        }
        synchronized (this) {
            current = cached;
            now = System.currentTimeMillis();
            if (current != null && current.expiresAtMillis() > now) {
                return current.html();
            }
            String loaded = readConfiguredSource();
            if (loaded == null || loaded.isBlank()) {
                if (current != null) {
                    return current.html();
                }
                loaded = fallbackHtml;
            }
            long ttlMillis = Math.max(1, properties.getSpa().getCacheTtlSeconds()) * 1000L;
            cached = new Cached(loaded, now + ttlMillis);
            return loaded;
        }
    }

    String fallbackHtml() {
        return fallbackHtml;
    }

    private String readConfiguredSource() {
        String path = properties.getSpa().getIndexPath();
        if (path != null && !path.isBlank()) {
            try {
                Path file = Path.of(path.trim());
                if (Files.isRegularFile(file)) {
                    return Files.readString(file, StandardCharsets.UTF_8);
                }
                log.warn("SPA index path is not a file: {}", path);
            } catch (IOException ex) {
                log.warn("Failed to read SPA index path {}", path, ex);
            }
        }
        String url = properties.getSpa().getIndexUrl();
        if (url != null && !url.isBlank()) {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(url.trim()))
                        .timeout(Duration.ofSeconds(3))
                        .GET()
                        .header("Accept", "text/html")
                        .build();
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() >= 200 && response.statusCode() < 300 && response.body() != null && !response.body().isBlank()) {
                    return response.body();
                }
                log.warn("SPA index URL {} returned HTTP {}", url, response.statusCode());
            } catch (Exception ex) {
                log.warn("Failed to fetch SPA index from {}", url, ex);
            }
        }
        return null;
    }

    private String loadFallback() {
        try {
            return new ClassPathResource("seo/spa-fallback.html").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return """
                    <!doctype html>
                    <html lang="zh-CN">
                      <head>
                        <meta charset="UTF-8" />
                        <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                        <title>卢卡斯少</title>
                      </head>
                      <body>
                        <div id="root"></div>
                      </body>
                    </html>
                    """;
        }
    }

    private record Cached(String html, long expiresAtMillis) {
    }
}
