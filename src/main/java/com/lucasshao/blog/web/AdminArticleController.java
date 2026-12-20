package com.lucasshao.blog.web;

import com.lucasshao.blog.common.ApiResponse;
import com.lucasshao.blog.common.PageData;
import com.lucasshao.blog.service.ArticleService;
import com.lucasshao.blog.web.dto.Dtos;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/articles")
public class AdminArticleController {

    private final ArticleService articleService;

    public AdminArticleController(ArticleService articleService) {
        this.articleService = articleService;
    }

    @GetMapping
    public ApiResponse<PageData<Dtos.ArticleAdminListItem>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize
    ) {
        return ApiResponse.ok(articleService.adminList(status, page, pageSize));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Dtos.ArticleAdminDetail> create(@RequestBody Dtos.ArticleWriteRequest request) {
        return ApiResponse.created(articleService.create(request));
    }

    @GetMapping("/{id}")
    public ApiResponse<Dtos.ArticleAdminDetail> detail(@PathVariable String id) {
        return ApiResponse.ok(articleService.adminDetail(id));
    }

    @PutMapping("/{id}")
    public ApiResponse<Dtos.ArticleAdminDetail> update(
            @PathVariable String id,
            @RequestBody Dtos.ArticleWriteRequest request
    ) {
        return ApiResponse.ok(articleService.update(id, request));
    }

    @PostMapping("/{id}/publish")
    public ApiResponse<Dtos.ArticleAdminDetail> publish(@PathVariable String id) {
        return ApiResponse.ok(articleService.publish(id));
    }

    @PostMapping("/{id}/offline")
    public ApiResponse<Dtos.ArticleAdminDetail> offline(@PathVariable String id) {
        return ApiResponse.ok(articleService.offline(id));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable String id) {
        articleService.delete(id);
        return ApiResponse.ok();
    }
}
