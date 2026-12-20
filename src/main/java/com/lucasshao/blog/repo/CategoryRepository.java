package com.lucasshao.blog.repo;

import com.lucasshao.blog.domain.Category;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CategoryRepository extends JpaRepository<Category, String> {
    Optional<Category> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsByName(String name);

    boolean existsBySlugAndIdNot(String slug, String id);

    boolean existsByNameAndIdNot(String name, String id);

    List<Category> findAllByOrderBySortOrderAscCreatedAtDesc();

    @Query("""
            select c from Category c
            where exists (
                select 1 from Article a
                where a.category = c and a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED
            )
            order by c.sortOrder asc, c.createdAt desc
            """)
    List<Category> findPublicCategories();
}
