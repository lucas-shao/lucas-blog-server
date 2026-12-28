package com.lucasshao.blog.service;

import com.lucasshao.blog.common.ApiResponse;
import com.lucasshao.blog.common.BusinessException;
import com.lucasshao.blog.common.Ids;
import com.lucasshao.blog.common.PageData;
import com.lucasshao.blog.common.Pagination;
import com.lucasshao.blog.common.Slugs;
import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.domain.Article;
import com.lucasshao.blog.domain.ArticleStatus;
import com.lucasshao.blog.domain.Category;
import com.lucasshao.blog.domain.Project;
import com.lucasshao.blog.domain.Tag;
import com.lucasshao.blog.markdown.MarkdownSanitizer;
import com.lucasshao.blog.markdown.ReadingTime;
import com.lucasshao.blog.repo.ArticleRepository;
import com.lucasshao.blog.repo.CategoryRepository;
import com.lucasshao.blog.repo.ProjectRepository;
import com.lucasshao.blog.repo.TagRepository;
import com.lucasshao.blog.web.dto.Dtos;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ArticleService {

    private final ArticleRepository articleRepository;
    private final CategoryRepository categoryRepository;
    private final TagRepository tagRepository;
    private final ProjectRepository projectRepository;
    private final Mappers mappers;
    private final MarkdownSanitizer markdownSanitizer;
    private final IndexNowService indexNowService;

    public ArticleService(
            ArticleRepository articleRepository,
            CategoryRepository categoryRepository,
            TagRepository tagRepository,
            ProjectRepository projectRepository,
            Mappers mappers,
            MarkdownSanitizer markdownSanitizer,
            IndexNowService indexNowService
    ) {
        this.articleRepository = articleRepository;
        this.categoryRepository = categoryRepository;
        this.tagRepository = tagRepository;
        this.projectRepository = projectRepository;
        this.mappers = mappers;
        this.markdownSanitizer = markdownSanitizer;
        this.indexNowService = indexNowService;
    }

    @Transactional(readOnly = true)
    public PageData<Dtos.ArticleListItem> publicList(
            Integer page,
            Integer pageSize,
            String category,
            String tag,
            String project,
            Boolean featured
    ) {
        int p = Pagination.page(page);
        int size = Pagination.pageSize(pageSize, 10);
        Boolean featuredFilter = Boolean.TRUE.equals(featured) ? Boolean.TRUE : null;
        Page<Article> result = articleRepository.searchPublished(
                blankToNull(category),
                blankToNull(tag),
                blankToNull(project),
                featuredFilter,
                PageRequest.of(p - 1, size, Sort.by(Sort.Order.desc("publishedAt"), Sort.Order.desc("id")))
        );
        List<String> ids = result.getContent().stream().map(Article::getId).toList();
        List<Article> hydrated = ids.isEmpty() ? List.of() : articleRepository.findAllWithGraphByIdIn(ids);
        List<Dtos.ArticleListItem> items = ids.stream()
                .map(id -> hydrated.stream().filter(article -> article.getId().equals(id)).findFirst().orElse(null))
                .filter(article -> article != null)
                .map(mappers::articleListItem)
                .toList();
        return PageData.of(items, p, size, result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public Dtos.ArticleDetailResponse publicDetail(String slug) {
        Article article = articleRepository.findWithGraphBySlugAndStatus(slug, ArticleStatus.PUBLISHED)
                .orElseThrow(() -> BusinessException.notFound("文章不存在"));
        Article previous = first(articleRepository.findPreviousPublished(
                article.getPublishedAt(), article.getId(), PageRequest.of(0, 1)));
        Article next = first(articleRepository.findNextPublished(
                article.getPublishedAt(), article.getId(), PageRequest.of(0, 1)));
        List<Dtos.ProjectPublicResponse> projects = mappers.visibleProjects(article).stream()
                .map(project -> mappers.projectPublic(project, articleRepository.countPublishedByProjectId(project.getId())))
                .toList();
        return new Dtos.ArticleDetailResponse(
                article.getId(),
                article.getTitle(),
                article.getSlug(),
                article.getSummary(),
                article.getContentMarkdown(),
                article.getCoverUrl(),
                article.isFeatured(),
                Times.toOffset(article.getPublishedAt()),
                Times.toOffset(article.getCreatedAt()),
                Times.toOffset(article.getUpdatedAt()),
                ReadingTime.minutes(article.getContentMarkdown()),
                mappers.categorySummary(article.getCategory()),
                mappers.tags(article),
                projects,
                mappers.nav(previous),
                mappers.nav(next)
        );
    }

    @Transactional(readOnly = true)
    public PageData<Dtos.ArticleAdminListItem> adminList(String status, Integer page, Integer pageSize) {
        int p = Pagination.page(page);
        int size = Pagination.pageSize(pageSize, 20);
        PageRequest pageable = PageRequest.of(p - 1, size, Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("id")));
        Page<Article> result;
        if (status == null || status.isBlank()) {
            result = articleRepository.findAll(pageable);
        } else {
            ArticleStatus parsed = parseStatus(status);
            result = articleRepository.findByStatus(parsed, pageable);
        }
        List<String> ids = result.getContent().stream().map(Article::getId).toList();
        List<Article> hydrated = ids.isEmpty() ? List.of() : articleRepository.findAllWithGraphByIdIn(ids);
        List<Dtos.ArticleAdminListItem> items = ids.stream()
                .map(id -> hydrated.stream().filter(article -> article.getId().equals(id)).findFirst().orElse(null))
                .filter(article -> article != null)
                .map(mappers::adminListItem)
                .toList();
        return PageData.of(items, p, size, result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public Dtos.ArticleAdminDetail adminDetail(String id) {
        return mappers.adminDetail(requireArticle(id));
    }

    @Transactional
    public Dtos.ArticleAdminDetail create(Dtos.ArticleWriteRequest request) {
        if (request.title() == null || request.title().isBlank()) {
            throw BusinessException.validation("标题不能为空", List.of(new ApiResponse.FieldError("title", "标题不能为空")));
        }
        if (request.title().trim().length() > 150) {
            throw BusinessException.validation("标题过长");
        }
        Article article = new Article();
        article.setId(Ids.ulid());
        article.setTitle(request.title().trim());
        article.setStatus(ArticleStatus.DRAFT);
        article.setFeatured(Boolean.TRUE.equals(request.isFeatured()));
        article.setCreatedAt(Times.nowLocal());
        article.setUpdatedAt(Times.nowLocal());
        applyEditable(article, request, false);
        return mappers.adminDetail(articleRepository.save(article));
    }

    @Transactional
    public Dtos.ArticleAdminDetail update(String id, Dtos.ArticleWriteRequest request) {
        Article article = requireArticle(id);
        if (request.status() != null && request.status() != article.getStatus()) {
            throw BusinessException.invalidState("不能通过保存接口修改文章状态");
        }
        if (article.getStatus() == ArticleStatus.PUBLISHED) {
            validateForPublish(mergeForValidation(article, request));
        }
        applyEditable(article, request, article.getPublishedAt() != null);
        if (article.getStatus() == ArticleStatus.PUBLISHED) {
            validatePersistedPublish(article);
        }
        article.setUpdatedAt(Times.nowLocal());
        Dtos.ArticleAdminDetail saved = mappers.adminDetail(articleRepository.save(article));
        notifyIfPublished(article);
        return saved;
    }

    @Transactional
    public Dtos.ArticleAdminDetail publish(String id) {
        Article article = requireArticle(id);
        if (article.getStatus() == ArticleStatus.PUBLISHED) {
            throw BusinessException.invalidState("文章已发布");
        }
        if (article.getStatus() != ArticleStatus.DRAFT && article.getStatus() != ArticleStatus.OFFLINE) {
            throw BusinessException.invalidState("当前状态不允许发布");
        }
        validatePersistedPublish(article);
        article.setStatus(ArticleStatus.PUBLISHED);
        if (article.getPublishedAt() == null) {
            article.setPublishedAt(Times.nowLocal());
        }
        article.setUpdatedAt(Times.nowLocal());
        Dtos.ArticleAdminDetail saved = mappers.adminDetail(articleRepository.save(article));
        notifyIfPublished(article);
        return saved;
    }

    @Transactional
    public Dtos.ArticleAdminDetail offline(String id) {
        Article article = requireArticle(id);
        if (article.getStatus() != ArticleStatus.PUBLISHED) {
            throw BusinessException.invalidState("仅已发布文章可以下线");
        }
        article.setStatus(ArticleStatus.OFFLINE);
        article.setUpdatedAt(Times.nowLocal());
        return mappers.adminDetail(articleRepository.save(article));
    }

    @Transactional
    public void delete(String id) {
        Article article = requireArticle(id);
        if (article.getStatus() != ArticleStatus.DRAFT || article.getPublishedAt() != null) {
            throw BusinessException.invalidState("仅允许删除从未发布的草稿");
        }
        articleRepository.delete(article);
    }

    private void applyEditable(Article article, Dtos.ArticleWriteRequest request, boolean slugLocked) {
        if (request.title() != null) {
            if (request.title().isBlank()) {
                throw BusinessException.validation("标题不能为空");
            }
            article.setTitle(request.title().trim());
        }
        if (request.slug() != null) {
            String slug = blankToNull(request.slug());
            if (slugLocked && slug != null && !slug.equals(article.getSlug())) {
                throw BusinessException.invalidState("首次发布后 slug 已锁定");
            }
            if (slug != null) {
                Slugs.requireValid(slug, "slug");
                if (articleRepository.existsBySlugAndIdNot(slug, article.getId())
                        || (article.getId() != null && article.getSlug() == null && articleRepository.existsBySlug(slug))) {
                    throw BusinessException.slugConflict("文章 slug 已存在");
                }
                if (article.getSlug() == null && articleRepository.existsBySlug(slug)) {
                    throw BusinessException.slugConflict("文章 slug 已存在");
                }
            }
            if (!slugLocked) {
                article.setSlug(slug);
            }
        }
        if (request.summary() != null) {
            article.setSummary(blankToNull(request.summary()));
        }
        if (request.contentMarkdown() != null) {
            article.setContentMarkdown(markdownSanitizer.sanitize(request.contentMarkdown()));
        }
        if (request.coverUrl() != null) {
            article.setCoverUrl(blankToNull(request.coverUrl()));
        }
        if (request.categoryId() != null) {
            if (request.categoryId().isBlank()) {
                article.setCategory(null);
            } else {
                Category category = categoryRepository.findById(request.categoryId())
                        .orElseThrow(() -> BusinessException.validation("分类不存在"));
                article.setCategory(category);
            }
        }
        if (request.tagIds() != null) {
            if (request.tagIds().size() > 10) {
                throw BusinessException.validation("每篇文章最多 10 个标签");
            }
            Set<Tag> tags = new LinkedHashSet<>();
            for (String tagId : request.tagIds()) {
                tags.add(tagRepository.findById(tagId).orElseThrow(() -> BusinessException.validation("标签不存在")));
            }
            article.setTags(tags);
        }
        if (request.projectIds() != null) {
            if (request.projectIds().size() > 5) {
                throw BusinessException.validation("每篇文章最多关联 5 个作品");
            }
            Set<Project> projects = new LinkedHashSet<>();
            for (String projectId : request.projectIds()) {
                projects.add(projectRepository.findById(projectId)
                        .orElseThrow(() -> BusinessException.validation("作品不存在")));
            }
            article.setProjects(projects);
        }
        if (request.isFeatured() != null) {
            article.setFeatured(request.isFeatured());
        }
        if (article.getSlug() != null && articleRepository.existsBySlugAndIdNot(article.getSlug(), article.getId())) {
            throw BusinessException.slugConflict("文章 slug 已存在");
        }
    }

    private Dtos.ArticleWriteRequest mergeForValidation(Article article, Dtos.ArticleWriteRequest request) {
        return new Dtos.ArticleWriteRequest(
                request.title() != null ? request.title() : article.getTitle(),
                request.slug() != null ? request.slug() : article.getSlug(),
                request.summary() != null ? request.summary() : article.getSummary(),
                request.contentMarkdown() != null ? request.contentMarkdown() : article.getContentMarkdown(),
                request.coverUrl() != null ? request.coverUrl() : article.getCoverUrl(),
                request.categoryId() != null ? request.categoryId() : (article.getCategory() == null ? null : article.getCategory().getId()),
                request.tagIds() != null ? request.tagIds() : article.getTags().stream().map(Tag::getId).toList(),
                request.projectIds() != null ? request.projectIds() : article.getProjects().stream().map(Project::getId).toList(),
                request.isFeatured() != null ? request.isFeatured() : article.isFeatured(),
                article.getStatus()
        );
    }

    private void validateForPublish(Dtos.ArticleWriteRequest request) {
        List<ApiResponse.FieldError> errors = new ArrayList<>();
        if (request.title() == null || request.title().isBlank()) {
            errors.add(new ApiResponse.FieldError("title", "发布时标题不能为空"));
        }
        if (request.slug() == null || request.slug().isBlank()) {
            errors.add(new ApiResponse.FieldError("slug", "发布时 slug 不能为空"));
        } else if (!Slugs.isValid(request.slug().trim())) {
            errors.add(new ApiResponse.FieldError("slug", "slug 格式无效"));
        }
        if (request.summary() == null || request.summary().isBlank()) {
            errors.add(new ApiResponse.FieldError("summary", "发布时摘要不能为空"));
        }
        if (request.contentMarkdown() == null || request.contentMarkdown().isBlank()) {
            errors.add(new ApiResponse.FieldError("contentMarkdown", "发布时正文不能为空"));
        }
        if (request.categoryId() == null || request.categoryId().isBlank()) {
            errors.add(new ApiResponse.FieldError("categoryId", "发布时必须选择分类"));
        }
        if (request.tagIds() != null && request.tagIds().size() > 10) {
            errors.add(new ApiResponse.FieldError("tagIds", "每篇文章最多 10 个标签"));
        }
        if (request.projectIds() != null && request.projectIds().size() > 5) {
            errors.add(new ApiResponse.FieldError("projectIds", "每篇文章最多关联 5 个作品"));
        }
        if (!errors.isEmpty()) {
            throw BusinessException.validation("发布校验失败", errors);
        }
    }

    private void validatePersistedPublish(Article article) {
        validateForPublish(new Dtos.ArticleWriteRequest(
                article.getTitle(),
                article.getSlug(),
                article.getSummary(),
                article.getContentMarkdown(),
                article.getCoverUrl(),
                article.getCategory() == null ? null : article.getCategory().getId(),
                article.getTags().stream().map(Tag::getId).toList(),
                article.getProjects().stream().map(Project::getId).toList(),
                article.isFeatured(),
                article.getStatus()
        ));
        if (article.getSlug() != null && articleRepository.existsBySlugAndIdNot(article.getSlug(), article.getId())) {
            throw BusinessException.slugConflict("文章 slug 已存在");
        }
    }

    private Article requireArticle(String id) {
        return articleRepository.findWithGraphById(id)
                .orElseThrow(() -> BusinessException.notFound("文章不存在"));
    }

    private ArticleStatus parseStatus(String status) {
        try {
            return ArticleStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw BusinessException.validation("文章状态无效");
        }
    }

    private Article first(List<Article> articles) {
        return articles == null || articles.isEmpty() ? null : articles.getFirst();
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private void notifyIfPublished(Article article) {
        if (article.getStatus() != ArticleStatus.PUBLISHED || article.getSlug() == null || article.getSlug().isBlank()) {
            return;
        }
        String slug = article.getSlug();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    indexNowService.notifyArticlePublished(slug);
                }
            });
            return;
        }
        indexNowService.notifyArticlePublished(slug);
    }
}
