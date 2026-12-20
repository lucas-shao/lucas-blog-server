package com.lucasshao.blog.service;

import com.lucasshao.blog.common.BusinessException;
import com.lucasshao.blog.common.Ids;
import com.lucasshao.blog.common.Slugs;
import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.domain.Category;
import com.lucasshao.blog.domain.Tag;
import com.lucasshao.blog.repo.ArticleRepository;
import com.lucasshao.blog.repo.CategoryRepository;
import com.lucasshao.blog.repo.TagRepository;
import com.lucasshao.blog.web.dto.Dtos;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaxonomyService {

    private final CategoryRepository categoryRepository;
    private final TagRepository tagRepository;
    private final ArticleRepository articleRepository;

    public TaxonomyService(
            CategoryRepository categoryRepository,
            TagRepository tagRepository,
            ArticleRepository articleRepository
    ) {
        this.categoryRepository = categoryRepository;
        this.tagRepository = tagRepository;
        this.articleRepository = articleRepository;
    }

    @Transactional(readOnly = true)
    public List<Dtos.CategoryPublicResponse> publicCategories() {
        return categoryRepository.findPublicCategories().stream()
                .map(category -> new Dtos.CategoryPublicResponse(
                        category.getId(),
                        category.getName(),
                        category.getSlug(),
                        category.getSortOrder(),
                        articleRepository.countPublishedByCategoryId(category.getId())
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Dtos.TagPublicResponse> publicTags() {
        return tagRepository.findPublicTags().stream()
                .map(tag -> new Dtos.TagPublicResponse(
                        tag.getId(),
                        tag.getName(),
                        tag.getSlug(),
                        articleRepository.countPublishedByTagId(tag.getId())
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Dtos.CategoryAdminResponse> adminCategories() {
        return categoryRepository.findAllByOrderBySortOrderAscCreatedAtDesc().stream()
                .map(this::toAdminCategory)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Dtos.TagAdminResponse> adminTags() {
        return tagRepository.findAllByOrderByNameAsc().stream()
                .map(this::toAdminTag)
                .toList();
    }

    @Transactional
    public Dtos.CategoryAdminResponse createCategory(Dtos.CategoryWriteRequest request) {
        String name = request.name().trim();
        String slug = request.slug().trim();
        Slugs.requireValid(slug, "slug");
        if (categoryRepository.existsByName(name)) {
            throw BusinessException.validation("分类名称已存在");
        }
        if (categoryRepository.existsBySlug(slug)) {
            throw BusinessException.slugConflict("分类 slug 已存在");
        }
        Category category = new Category();
        category.setId(Ids.ulid());
        category.setName(name);
        category.setSlug(slug);
        category.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        category.setCreatedAt(Times.nowLocal());
        category.setUpdatedAt(Times.nowLocal());
        return toAdminCategory(categoryRepository.save(category));
    }

    @Transactional
    public Dtos.CategoryAdminResponse updateCategory(String id, Dtos.CategoryWriteRequest request) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("分类不存在"));
        String name = request.name().trim();
        String slug = request.slug().trim();
        Slugs.requireValid(slug, "slug");
        if (categoryRepository.existsByNameAndIdNot(name, id)) {
            throw BusinessException.validation("分类名称已存在");
        }
        if (!slug.equals(category.getSlug())) {
            if (articleRepository.countEverPublishedByCategoryId(id) > 0) {
                throw BusinessException.invalidState("分类已被公开文章使用，slug 已锁定");
            }
            if (categoryRepository.existsBySlugAndIdNot(slug, id)) {
                throw BusinessException.slugConflict("分类 slug 已存在");
            }
            category.setSlug(slug);
        }
        category.setName(name);
        if (request.sortOrder() != null) {
            category.setSortOrder(request.sortOrder());
        }
        category.setUpdatedAt(Times.nowLocal());
        return toAdminCategory(categoryRepository.save(category));
    }

    @Transactional
    public void deleteCategory(String id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("分类不存在"));
        long count = articleRepository.countByCategory_Id(id);
        if (count > 0) {
            throw BusinessException.resourceInUse("分类仍被 " + count + " 篇文章引用，无法删除");
        }
        categoryRepository.delete(category);
    }

    @Transactional
    public Dtos.TagAdminResponse createTag(Dtos.TagWriteRequest request) {
        String name = request.name().trim();
        String slug = request.slug().trim();
        Slugs.requireValid(slug, "slug");
        if (tagRepository.existsByName(name)) {
            throw BusinessException.validation("标签名称已存在");
        }
        if (tagRepository.existsBySlug(slug)) {
            throw BusinessException.slugConflict("标签 slug 已存在");
        }
        Tag tag = new Tag();
        tag.setId(Ids.ulid());
        tag.setName(name);
        tag.setSlug(slug);
        tag.setCreatedAt(Times.nowLocal());
        tag.setUpdatedAt(Times.nowLocal());
        return toAdminTag(tagRepository.save(tag));
    }

    @Transactional
    public Dtos.TagAdminResponse updateTag(String id, Dtos.TagWriteRequest request) {
        Tag tag = tagRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("标签不存在"));
        String name = request.name().trim();
        String slug = request.slug().trim();
        Slugs.requireValid(slug, "slug");
        if (tagRepository.existsByNameAndIdNot(name, id)) {
            throw BusinessException.validation("标签名称已存在");
        }
        if (!slug.equals(tag.getSlug())) {
            if (articleRepository.countEverPublishedByTagId(id) > 0) {
                throw BusinessException.invalidState("标签已被公开文章使用，slug 已锁定");
            }
            if (tagRepository.existsBySlugAndIdNot(slug, id)) {
                throw BusinessException.slugConflict("标签 slug 已存在");
            }
            tag.setSlug(slug);
        }
        tag.setName(name);
        tag.setUpdatedAt(Times.nowLocal());
        return toAdminTag(tagRepository.save(tag));
    }

    @Transactional
    public void deleteTag(String id) {
        Tag tag = tagRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("标签不存在"));
        long count = articleRepository.countByTagId(id);
        if (count > 0) {
            throw BusinessException.resourceInUse("标签仍被 " + count + " 篇文章引用，无法删除");
        }
        tagRepository.delete(tag);
    }

    private Dtos.CategoryAdminResponse toAdminCategory(Category category) {
        return new Dtos.CategoryAdminResponse(
                category.getId(),
                category.getName(),
                category.getSlug(),
                category.getSortOrder(),
                articleRepository.countByCategory_Id(category.getId()),
                Times.toOffset(category.getCreatedAt()),
                Times.toOffset(category.getUpdatedAt())
        );
    }

    private Dtos.TagAdminResponse toAdminTag(Tag tag) {
        return new Dtos.TagAdminResponse(
                tag.getId(),
                tag.getName(),
                tag.getSlug(),
                articleRepository.countByTagId(tag.getId()),
                Times.toOffset(tag.getCreatedAt()),
                Times.toOffset(tag.getUpdatedAt())
        );
    }
}
