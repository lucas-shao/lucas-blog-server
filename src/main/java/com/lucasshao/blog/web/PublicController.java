package com.lucasshao.blog.web;

import com.lucasshao.blog.common.ApiResponse;
import com.lucasshao.blog.common.PageData;
import com.lucasshao.blog.service.ArticleService;
import com.lucasshao.blog.service.ProfileService;
import com.lucasshao.blog.service.ProjectService;
import com.lucasshao.blog.service.TaxonomyService;
import com.lucasshao.blog.web.dto.Dtos;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PublicController {

    private final ProfileService profileService;
    private final ArticleService articleService;
    private final TaxonomyService taxonomyService;
    private final ProjectService projectService;

    public PublicController(
            ProfileService profileService,
            ArticleService articleService,
            TaxonomyService taxonomyService,
            ProjectService projectService
    ) {
        this.profileService = profileService;
        this.articleService = articleService;
        this.taxonomyService = taxonomyService;
        this.projectService = projectService;
    }

    @GetMapping("/health")
    public ApiResponse<Dtos.HealthResponse> health() {
        return ApiResponse.ok(new Dtos.HealthResponse("UP"));
    }

    @GetMapping("/profile")
    public ApiResponse<Dtos.ProfileResponse> profile() {
        return ApiResponse.ok(profileService.publicProfile());
    }

    @GetMapping("/articles")
    public ApiResponse<PageData<Dtos.ArticleListItem>> articles(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String project,
            @RequestParam(required = false) Boolean featured
    ) {
        return ApiResponse.ok(articleService.publicList(page, pageSize, category, tag, project, featured));
    }

    @GetMapping("/articles/{slug}")
    public ApiResponse<Dtos.ArticleDetailResponse> article(@PathVariable String slug) {
        return ApiResponse.ok(articleService.publicDetail(slug));
    }

    @GetMapping("/categories")
    public ApiResponse<List<Dtos.CategoryPublicResponse>> categories() {
        return ApiResponse.ok(taxonomyService.publicCategories());
    }

    @GetMapping("/tags")
    public ApiResponse<List<Dtos.TagPublicResponse>> tags() {
        return ApiResponse.ok(taxonomyService.publicTags());
    }

    @GetMapping("/projects")
    public ApiResponse<List<Dtos.ProjectPublicResponse>> projects(
            @RequestParam(required = false) Boolean featured,
            @RequestParam(required = false) Integer limit
    ) {
        return ApiResponse.ok(projectService.publicProjects(featured, limit));
    }
}
