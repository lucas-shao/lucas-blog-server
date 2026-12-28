package com.lucasshao.blog.web;

import com.lucasshao.blog.seo.SeoPage;
import com.lucasshao.blog.service.IndexNowService;
import com.lucasshao.blog.service.SeoHtmlService;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class IndexNowController {

    private final IndexNowService indexNowService;
    private final SeoHtmlService seoHtmlService;

    public IndexNowController(IndexNowService indexNowService, SeoHtmlService seoHtmlService) {
        this.indexNowService = indexNowService;
        this.seoHtmlService = seoHtmlService;
    }

    @GetMapping("/{key}.txt")
    public ResponseEntity<?> keyFile(@PathVariable String key) {
        if (indexNowService.enabled() && indexNowService.configuredKey().equals(key)) {
            return ResponseEntity.ok()
                    .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                    .header("Cache-Control", "public, max-age=300")
                    .body(indexNowService.configuredKey());
        }
        SeoPage page = seoHtmlService.notFound();
        return SeoHtmlController.html(page);
    }
}
