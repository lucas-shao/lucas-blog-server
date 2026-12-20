package com.lucasshao.blog.web;

import com.lucasshao.blog.common.ApiResponse;
import com.lucasshao.blog.service.TaxonomyService;
import com.lucasshao.blog.web.dto.Dtos;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminTaxonomyController {

    private final TaxonomyService taxonomyService;

    public AdminTaxonomyController(TaxonomyService taxonomyService) {
        this.taxonomyService = taxonomyService;
    }

    @GetMapping("/categories")
    public ApiResponse<List<Dtos.CategoryAdminResponse>> categories() {
        return ApiResponse.ok(taxonomyService.adminCategories());
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Dtos.CategoryAdminResponse> createCategory(@Valid @RequestBody Dtos.CategoryWriteRequest request) {
        return ApiResponse.created(taxonomyService.createCategory(request));
    }

    @PutMapping("/categories/{id}")
    public ApiResponse<Dtos.CategoryAdminResponse> updateCategory(
            @PathVariable String id,
            @Valid @RequestBody Dtos.CategoryWriteRequest request
    ) {
        return ApiResponse.ok(taxonomyService.updateCategory(id, request));
    }

    @DeleteMapping("/categories/{id}")
    public ApiResponse<Void> deleteCategory(@PathVariable String id) {
        taxonomyService.deleteCategory(id);
        return ApiResponse.ok();
    }

    @GetMapping("/tags")
    public ApiResponse<List<Dtos.TagAdminResponse>> tags() {
        return ApiResponse.ok(taxonomyService.adminTags());
    }

    @PostMapping("/tags")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Dtos.TagAdminResponse> createTag(@Valid @RequestBody Dtos.TagWriteRequest request) {
        return ApiResponse.created(taxonomyService.createTag(request));
    }

    @PutMapping("/tags/{id}")
    public ApiResponse<Dtos.TagAdminResponse> updateTag(
            @PathVariable String id,
            @Valid @RequestBody Dtos.TagWriteRequest request
    ) {
        return ApiResponse.ok(taxonomyService.updateTag(id, request));
    }

    @DeleteMapping("/tags/{id}")
    public ApiResponse<Void> deleteTag(@PathVariable String id) {
        taxonomyService.deleteTag(id);
        return ApiResponse.ok();
    }
}
