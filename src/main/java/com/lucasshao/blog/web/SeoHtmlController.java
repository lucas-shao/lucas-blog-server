package com.lucasshao.blog.web;

import com.lucasshao.blog.seo.SeoPage;
import com.lucasshao.blog.service.SeoHtmlService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
public class SeoHtmlController {

    private static final MediaType HTML_UTF8 = MediaType.parseMediaType("text/html;charset=UTF-8");

    private final SeoHtmlService seoHtmlService;

    public SeoHtmlController(SeoHtmlService seoHtmlService) {
        this.seoHtmlService = seoHtmlService;
    }

    @GetMapping(value = "/", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> home() {
        return html(seoHtmlService.home());
    }

    @GetMapping(value = "/articles", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> articles() {
        return html(seoHtmlService.articles());
    }

    @GetMapping(value = "/articles/{slug}", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> article(@PathVariable String slug) {
        return html(seoHtmlService.article(slug));
    }

    @GetMapping(value = "/showcase", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> showcase() {
        return html(seoHtmlService.showcase());
    }

    @GetMapping(value = "/about", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> about() {
        return html(seoHtmlService.about());
    }

    @GetMapping(value = {"/404", "/404/"}, produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> notFoundPage() {
        return html(seoHtmlService.notFound());
    }

    @GetMapping(value = {"/admin", "/admin/", "/admin/**"}, produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> admin() {
        SeoPage page = seoHtmlService.adminShell();
        return html(page, true);
    }

    public static ResponseEntity<String> html(SeoPage page) {
        return html(page, page.noIndex());
    }

    public static ResponseEntity<String> html(SeoPage page, boolean admin) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(page.status())
                .contentType(HTML_UTF8)
                .cacheControl(CacheControl.noCache());
        if (page.noIndex()) {
            builder.header("X-Robots-Tag", "noindex, nofollow");
        }
        if (admin) {
            builder.header("X-Robots-Tag", "noindex, nofollow");
        }
        return builder.body(page.html());
    }
}
