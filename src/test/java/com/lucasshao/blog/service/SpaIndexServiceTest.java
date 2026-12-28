package com.lucasshao.blog.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.lucasshao.blog.config.BlogProperties;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpaIndexServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void usesFallbackWhenNoSourceConfigured() {
        SpaIndexService service = new SpaIndexService(new BlogProperties());
        assertThat(service.loadIndexHtml()).contains("id=\"root\"").contains("卢卡斯少");
    }

    @Test
    void readsLocalPathAndRemoteUrlWithCache() throws Exception {
        Path index = tempDir.resolve("index.html");
        Files.writeString(index, "<html><body><div id=\"root\">local-shell</div></body></html>");

        BlogProperties local = new BlogProperties();
        local.getSpa().setIndexPath(index.toString());
        local.getSpa().setCacheTtlSeconds(30);
        SpaIndexService localService = new SpaIndexService(local);
        assertThat(localService.loadIndexHtml()).contains("local-shell");

        AtomicInteger hits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/index.html", exchange -> {
            hits.incrementAndGet();
            byte[] body = "<html><body><div id=\"root\">remote-shell</div><script src=\"/assets/app.js\"></script></body></html>"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=UTF-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            BlogProperties remote = new BlogProperties();
            remote.getSpa().setIndexUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/index.html");
            remote.getSpa().setCacheTtlSeconds(30);
            SpaIndexService remoteService = new SpaIndexService(remote);
            assertThat(remoteService.loadIndexHtml()).contains("remote-shell").contains("/assets/app.js");
            assertThat(remoteService.loadIndexHtml()).contains("remote-shell");
            assertThat(hits.get()).isEqualTo(1);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void fallsBackWhenRemoteSourceFails() {
        BlogProperties properties = new BlogProperties();
        properties.getSpa().setIndexUrl("http://127.0.0.1:1/index.html");
        SpaIndexService service = new SpaIndexService(properties);
        assertThat(service.loadIndexHtml()).contains("id=\"root\"");
    }
}
