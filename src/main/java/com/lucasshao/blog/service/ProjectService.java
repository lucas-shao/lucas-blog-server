package com.lucasshao.blog.service;

import com.lucasshao.blog.common.BusinessException;
import com.lucasshao.blog.common.Ids;
import com.lucasshao.blog.common.Slugs;
import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.domain.Project;
import com.lucasshao.blog.domain.ProjectStatus;
import com.lucasshao.blog.repo.ArticleRepository;
import com.lucasshao.blog.repo.ProjectRepository;
import com.lucasshao.blog.web.dto.Dtos;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final ArticleRepository articleRepository;
    private final Mappers mappers;
    private final JsonLists jsonLists;

    public ProjectService(
            ProjectRepository projectRepository,
            ArticleRepository articleRepository,
            Mappers mappers,
            JsonLists jsonLists
    ) {
        this.projectRepository = projectRepository;
        this.articleRepository = articleRepository;
        this.mappers = mappers;
        this.jsonLists = jsonLists;
    }

    @Transactional(readOnly = true)
    public List<Dtos.ProjectPublicResponse> publicProjects(Boolean featured, Integer limit) {
        List<Project> projects = Boolean.TRUE.equals(featured)
                ? projectRepository.findByVisibleTrueAndFeaturedTrueOrderBySortOrderAscCreatedAtDesc()
                : projectRepository.findByVisibleTrueOrderBySortOrderAscCreatedAtDesc();
        if (limit != null) {
            if (limit < 1 || limit > 100) {
                throw BusinessException.validation("limit 必须在 1 到 100 之间");
            }
            projects = projects.stream().limit(limit).toList();
        }
        return projects.stream()
                .map(project -> mappers.projectPublic(project, articleRepository.countPublishedByProjectId(project.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Dtos.ProjectAdminResponse> adminProjects() {
        return projectRepository.findAllByOrderBySortOrderAscCreatedAtDesc().stream()
                .map(project -> mappers.projectAdmin(project, articleRepository.countPublishedByProjectId(project.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public Dtos.ProjectAdminResponse adminProject(String id) {
        Project project = projectRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("作品不存在"));
        return mappers.projectAdmin(project, articleRepository.countPublishedByProjectId(project.getId()));
    }

    @Transactional
    public Dtos.ProjectAdminResponse create(Dtos.ProjectWriteRequest request) {
        validateWrite(request, true, null);
        Project project = new Project();
        project.setId(Ids.ulid());
        apply(project, request, true);
        project.setCreatedAt(Times.nowLocal());
        project.setUpdatedAt(Times.nowLocal());
        Project saved = projectRepository.save(project);
        return mappers.projectAdmin(saved, 0);
    }

    @Transactional
    public Dtos.ProjectAdminResponse update(String id, Dtos.ProjectWriteRequest request) {
        Project project = projectRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("作品不存在"));
        validateWrite(request, false, id);
        apply(project, request, false);
        project.setUpdatedAt(Times.nowLocal());
        Project saved = projectRepository.save(project);
        return mappers.projectAdmin(saved, articleRepository.countPublishedByProjectId(saved.getId()));
    }

    private void validateWrite(Dtos.ProjectWriteRequest request, boolean creating, String id) {
        if (creating) {
            requireText(request.name(), "name", "作品名称不能为空");
            requireText(request.slug(), "slug", "作品 slug 不能为空");
            requireText(request.summary(), "summary", "作品简介不能为空");
            if (request.status() == null) {
                throw BusinessException.validation("作品状态不能为空");
            }
        }
        if (request.slug() != null && !request.slug().isBlank()) {
            String slug = request.slug().trim();
            Slugs.requireValid(slug, "slug");
            boolean conflict = creating
                    ? projectRepository.existsBySlug(slug)
                    : projectRepository.existsBySlugAndIdNot(slug, id);
            if (conflict) {
                throw BusinessException.slugConflict("作品 slug 已存在");
            }
        }
        if (request.techStack() != null && request.techStack().size() > 8) {
            throw BusinessException.validation("技术标签最多 8 个");
        }
        if (request.name() != null && request.name().length() > 80) {
            throw BusinessException.validation("作品名称过长");
        }
        if (request.summary() != null && request.summary().length() > 200) {
            throw BusinessException.validation("作品简介过长");
        }
    }

    private void apply(Project project, Dtos.ProjectWriteRequest request, boolean creating) {
        if (request.name() != null) {
            project.setName(request.name().trim());
        }
        if (request.slug() != null) {
            project.setSlug(request.slug().trim());
        }
        if (request.summary() != null) {
            project.setSummary(request.summary().trim());
        }
        if (request.coverUrl() != null || creating) {
            project.setCoverUrl(blankToNull(request.coverUrl()));
        }
        if (request.productUrl() != null || creating) {
            project.setProductUrl(blankToNull(request.productUrl()));
        }
        if (request.githubUrl() != null || creating) {
            project.setGithubUrl(blankToNull(request.githubUrl()));
        }
        if (request.techStack() != null || creating) {
            project.setTechStack(jsonLists.write(request.techStack() == null ? List.of() : request.techStack()));
        }
        if (request.status() != null) {
            project.setStatus(request.status());
        } else if (creating) {
            project.setStatus(ProjectStatus.IDEA);
        }
        if (request.isVisible() != null) {
            project.setVisible(request.isVisible());
        } else if (creating) {
            project.setVisible(false);
        }
        if (request.isFeatured() != null) {
            project.setFeatured(request.isFeatured());
        } else if (creating) {
            project.setFeatured(false);
        }
        if (request.sortOrder() != null) {
            project.setSortOrder(request.sortOrder());
        } else if (creating) {
            project.setSortOrder(0);
        }
        if (request.launchedAt() != null || creating) {
            project.setLaunchedAt(Times.toLocal(request.launchedAt()));
        }
    }

    private void requireText(String value, String field, String message) {
        if (value == null || value.isBlank()) {
            throw BusinessException.validation(message);
        }
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
