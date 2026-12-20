package com.lucasshao.blog.repo;

import com.lucasshao.blog.domain.Tag;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TagRepository extends JpaRepository<Tag, String> {
    Optional<Tag> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsByName(String name);

    boolean existsBySlugAndIdNot(String slug, String id);

    boolean existsByNameAndIdNot(String name, String id);

    List<Tag> findAllByOrderByNameAsc();

    @Query("""
            select t from Tag t
            where exists (
                select 1 from Article a join a.tags at
                where at = t and a.status = com.lucasshao.blog.domain.ArticleStatus.PUBLISHED
            )
            order by t.name asc
            """)
    List<Tag> findPublicTags();
}
