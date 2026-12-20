package com.lucasshao.blog.repo;

import com.lucasshao.blog.domain.SiteProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SiteProfileRepository extends JpaRepository<SiteProfile, String> {

    @Query("select p from SiteProfile p left join fetch p.socialLinks")
    java.util.List<SiteProfile> findAllWithLinks();
}
