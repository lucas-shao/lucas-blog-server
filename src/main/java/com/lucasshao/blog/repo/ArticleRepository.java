package com.lucasshao.blog.repo;

import com.lucasshao.blog.domain.Article;
import com.lucasshao.blog.domain.ArticleStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ArticleRepository extends JpaRepository<Article, String> {

    boolean existsBySlug(String slug);

    boolean existsBySlugAndIdNot(String slug, String id);

    long countByCategory_Id(String categoryId);

    @Query("select count(a) from Article a join a.tags t where t.id = :tagId")
    long countByTagId(@Param("tagId") String tagId);

    @Query("select count(a) from Article a join a.projects p where p.id = :projectId and a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED")
    long countPublishedByProjectId(@Param("projectId") String projectId);

    @Query("select count(a) from Article a where a.category.id = :categoryId and a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED")
    long countPublishedByCategoryId(@Param("categoryId") String categoryId);

    @Query("select count(a) from Article a join a.tags t where t.id = :tagId and a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED")
    long countPublishedByTagId(@Param("tagId") String tagId);

    @Query("select count(a) from Article a where a.category.id = :categoryId and a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED")
    long countPublishedArticlesUsingCategory(@Param("categoryId") String categoryId);

    @Query("select count(a) from Article a join a.tags t where t.id = :tagId and a.publishedAt is not null")
    long countEverPublishedByTagId(@Param("tagId") String tagId);

    @Query("select count(a) from Article a where a.category.id = :categoryId and a.publishedAt is not null")
    long countEverPublishedByCategoryId(@Param("categoryId") String categoryId);

    @EntityGraph(attributePaths = {"category", "tags", "projects"})
    Optional<Article> findWithGraphById(String id);

    @EntityGraph(attributePaths = {"category", "tags", "projects"})
    Optional<Article> findWithGraphBySlugAndStatus(String slug, ArticleStatus status);

    @Query("""
            select a from Article a
            where a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED
              and (:category is null or a.category.slug = :category)
              and (:tag is null or exists (select 1 from a.tags t where t.slug = :tag))
              and (:project is null or exists (select 1 from a.projects p where p.slug = :project))
              and (:featured is null or a.featured = :featured)
            """)
    Page<Article> searchPublished(
            @Param("category") String category,
            @Param("tag") String tag,
            @Param("project") String project,
            @Param("featured") Boolean featured,
            Pageable pageable
    );

    @EntityGraph(attributePaths = {"category", "tags", "projects"})
    @Query("select a from Article a where a.id in :ids")
    List<Article> findAllWithGraphByIdIn(@Param("ids") List<String> ids);

    Page<Article> findByStatus(ArticleStatus status, Pageable pageable);

    List<Article> findByStatusAndSlugIsNotNullOrderByUpdatedAtDesc(ArticleStatus status);

    @EntityGraph(attributePaths = {"category", "tags"})
    List<Article> findByStatusAndSlugIsNotNullOrderByPublishedAtDescIdDesc(ArticleStatus status);

    @Query("""
            select a from Article a
            where a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED
              and (
                    a.publishedAt < :publishedAt
                    or (a.publishedAt = :publishedAt and a.id < :id)
              )
            order by a.publishedAt desc, a.id desc
            """)
    List<Article> findPreviousPublished(
            @Param("publishedAt") LocalDateTime publishedAt,
            @Param("id") String id,
            Pageable pageable
    );

    @Query("""
            select a from Article a
            where a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED
              and (
                    a.publishedAt > :publishedAt
                    or (a.publishedAt = :publishedAt and a.id > :id)
              )
            order by a.publishedAt asc, a.id asc
            """)
    List<Article> findNextPublished(
            @Param("publishedAt") LocalDateTime publishedAt,
            @Param("id") String id,
            Pageable pageable
    );
}
