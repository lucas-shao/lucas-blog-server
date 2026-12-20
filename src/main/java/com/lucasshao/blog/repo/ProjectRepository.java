package com.lucasshao.blog.repo;

import com.lucasshao.blog.domain.Project;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectRepository extends JpaRepository<Project, String> {
    Optional<Project> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsBySlugAndIdNot(String slug, String id);

    List<Project> findAllByOrderBySortOrderAscCreatedAtDesc();

    List<Project> findByVisibleTrueOrderBySortOrderAscCreatedAtDesc();

    List<Project> findByVisibleTrueAndFeaturedTrueOrderBySortOrderAscCreatedAtDesc();
}
