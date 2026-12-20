package com.lucasshao.blog.service;

import com.lucasshao.blog.common.BusinessException;
import com.lucasshao.blog.common.Ids;
import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.domain.SiteProfile;
import com.lucasshao.blog.domain.SocialLink;
import com.lucasshao.blog.markdown.MarkdownSanitizer;
import com.lucasshao.blog.repo.SiteProfileRepository;
import com.lucasshao.blog.web.dto.Dtos;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProfileService {

    private final SiteProfileRepository siteProfileRepository;
    private final Mappers mappers;
    private final MarkdownSanitizer markdownSanitizer;

    public ProfileService(
            SiteProfileRepository siteProfileRepository,
            Mappers mappers,
            MarkdownSanitizer markdownSanitizer
    ) {
        this.siteProfileRepository = siteProfileRepository;
        this.mappers = mappers;
        this.markdownSanitizer = markdownSanitizer;
    }

    @Transactional(readOnly = true)
    public Dtos.ProfileResponse publicProfile() {
        return mappers.profile(requireProfile(), true);
    }

    @Transactional(readOnly = true)
    public Dtos.ProfileResponse adminProfile() {
        return mappers.profile(requireProfile(), false);
    }

    @Transactional
    public Dtos.ProfileResponse update(Dtos.ProfileWriteRequest request) {
        SiteProfile profile = requireProfile();
        profile.setSiteName(request.siteName().trim());
        profile.setDisplayName(request.displayName().trim());
        profile.setTagline(request.tagline().trim());
        profile.setBio(request.bio().trim());
        profile.setAvatarUrl(blankToNull(request.avatarUrl()));
        profile.setAboutMarkdown(markdownSanitizer.sanitize(request.aboutMarkdown()));
        profile.setSeoDescription(request.seoDescription().trim());
        profile.setUpdatedAt(Times.nowLocal());

        List<Dtos.SocialLinkWriteRequest> incoming = request.socialLinks() == null ? List.of() : request.socialLinks();
        profile.getSocialLinks().clear();
        int index = 0;
        for (Dtos.SocialLinkWriteRequest item : incoming) {
            SocialLink link = new SocialLink();
            link.setId(item.id() == null || item.id().isBlank() ? Ids.ulid() : item.id());
            link.setProfile(profile);
            link.setPlatform(item.platform());
            link.setLabel(item.label().trim());
            link.setValue(item.value().trim());
            link.setUrl(blankToNull(item.url()));
            link.setVisible(item.isVisible() == null || item.isVisible());
            link.setSortOrder(item.sortOrder() == null ? (index + 1) * 10 : item.sortOrder());
            profile.getSocialLinks().add(link);
            index++;
        }
        siteProfileRepository.save(profile);
        return mappers.profile(requireProfile(), false);
    }

    private SiteProfile requireProfile() {
        List<SiteProfile> profiles = siteProfileRepository.findAllWithLinks();
        if (profiles.isEmpty()) {
            throw BusinessException.notFound("站点资料不存在");
        }
        return profiles.getFirst();
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
