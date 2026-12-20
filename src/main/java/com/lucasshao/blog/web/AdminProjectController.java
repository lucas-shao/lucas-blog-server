package com.lucasshao.blog.web;

import com.lucasshao.blog.common.ApiResponse;
import com.lucasshao.blog.service.ProjectService;
import com.lucasshao.blog.web.dto.Dtos;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/projects")
public class AdminProjectController {

    private final ProjectService projectService;

    public AdminProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @GetMapping
    public ApiResponse<List<Dtos.ProjectAdminResponse>> list() {
        return ApiResponse.ok(projectService.adminProjects());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Dtos.ProjectAdminResponse> create(@RequestBody Dtos.ProjectWriteRequest request) {
        return ApiResponse.created(projectService.create(request));
    }

    @GetMapping("/{id}")
    public ApiResponse<Dtos.ProjectAdminResponse> detail(@PathVariable String id) {
        return ApiResponse.ok(projectService.adminProject(id));
    }

    @PutMapping("/{id}")
    public ApiResponse<Dtos.ProjectAdminResponse> update(
            @PathVariable String id,
            @RequestBody Dtos.ProjectWriteRequest request
    ) {
        return ApiResponse.ok(projectService.update(id, request));
    }
}
