package com.lucasshao.blog.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucasshao.blog.config.BlogProperties;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class IndexNowServiceTest {

    @Test
    void disabledKeyMakesNoHttpRequests() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/indexnow", exchange -> {
            hits.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            BlogProperties properties = new BlogProperties();
            properties.getIndexNow().setKey("");
            properties.getIndexNow().setEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/indexnow");
            IndexNowService service = new IndexNowService(properties, new ObjectMapper());
            service.notifyArticlePublished("hello-world");
            Thread.sleep(200);
            assertThat(hits.get()).isZero();
            service.shutdown();
        } finally {
            server.stop(0);
        }
    }
}
