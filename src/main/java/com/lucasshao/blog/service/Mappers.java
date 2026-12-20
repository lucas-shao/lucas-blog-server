package com.lucasshao.blog.service;

import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.domain.Article;
import com.lucasshao.blog.domain.Category;
import com.lucasshao.blog.domain.Project;
import com.lucasshao.blog.domain.SiteProfile;
import com.lucasshao.blog.domain.SocialLink;
import com.lucasshao.blog.domain.Tag;
import com.lucasshao.blog.markdown.ReadingTime;
import com.lucasshao.blog.web.dto.Dtos;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class Mappers {

    private final JsonLists jsonLists;

    public Mappers(JsonLists jsonLists) {
        this.jsonLists = jsonLists;
    }

    public Dtos.CategorySummary categorySummary(Category category) {
        if (category == null) {
            return null;
        }
        return new Dtos.CategorySummary(category.getId(), category.getName(), category.getSlug());
    }

    public Dtos.TagSummary tagSummary(Tag tag) {
        return new Dtos.TagSummary(tag.getId(), tag.getName(), tag.getSlug());
    }

    public Dtos.ProjectSummary projectSummary(Project project) {
        return new Dtos.ProjectSummary(
                project.getId(),
                project.getName(),
                project.getSlug(),
                project.getSummary(),
                project.getCoverUrl(),
                project.getStatus()
        );
    }

    public Dtos.ProjectPublicResponse projectPublic(Project project, long articleCount) {
        return new Dtos.ProjectPublicResponse(
                project.getId(),
                project.getName(),
                project.getSlug(),
                project.getSummary(),
                project.getCoverUrl(),
                project.getProductUrl(),
                project.getGithubUrl(),
                jsonLists.read(project.getTechStack()),
                project.getStatus(),
                project.isFeatured(),
                project.getSortOrder(),
                Times.toOffset(project.getLaunchedAt()),
                articleCount
        );
    }

    public Dtos.ProjectAdminResponse projectAdmin(Project project, long articleCount) {
        return new Dtos.ProjectAdminResponse(
                project.getId(),
                project.getName(),
                project.getSlug(),
                project.getSummary(),
                project.getCoverUrl(),
                project.getProductUrl(),
                project.getGithubUrl(),
                jsonLists.read(project.getTechStack()),
                project.getStatus(),
                project.isVisible(),
                project.isFeatured(),
                project.getSortOrder(),
                Times.toOffset(project.getLaunchedAt()),
                Times.toOffset(project.getCreatedAt()),
                Times.toOffset(project.getUpdatedAt()),
                articleCount
        );
    }

    public List<Dtos.TagSummary> tags(Article article) {
        return article.getTags().stream()
                .sorted(Comparator.comparing(Tag::getName))
                .map(this::tagSummary)
                .toList();
    }

    public List<Project> visibleProjects(Article article) {
        return article.getProjects().stream()
                .filter(Project::isVisible)
                .sorted(Comparator.comparingInt(Project::getSortOrder).thenComparing(Project::getCreatedAt).reversed())
                .toList();
    }

    public Dtos.ArticleListItem articleListItem(Article article) {
        return new Dtos.ArticleListItem(
                article.getId(),
                article.getTitle(),
                article.getSlug(),
                article.getSummary(),
                article.getCoverUrl(),
                article.isFeatured(),
                Times.toOffset(article.getPublishedAt()),
                Times.toOffset(article.getUpdatedAt()),
                ReadingTime.minutes(article.getContentMarkdown()),
                categorySummary(article.getCategory()),
                tags(article),
                visibleProjects(article).stream().map(this::projectSummary).toList()
        );
    }

    public Dtos.ArticleNav nav(Article article) {
        if (article == null) {
            return null;
        }
        return new Dtos.ArticleNav(
                article.getId(),
                article.getTitle(),
                article.getSlug(),
                Times.toOffset(article.getPublishedAt())
        );
    }

    public Dtos.ArticleAdminListItem adminListItem(Article article) {
        return new Dtos.ArticleAdminListItem(
                article.getId(),
                article.getTitle(),
                article.getSlug(),
                article.getStatus(),
                article.isFeatured(),
                categorySummary(article.getCategory()),
                Times.toOffset(article.getPublishedAt()),
                Times.toOffset(article.getCreatedAt()),
                Times.toOffset(article.getUpdatedAt())
        );
    }

    public Dtos.ArticleAdminDetail adminDetail(Article article) {
        return new Dtos.ArticleAdminDetail(
                article.getId(),
                article.getTitle(),
                article.getSlug(),
                article.getSummary(),
                article.getContentMarkdown(),
                article.getCoverUrl(),
                article.getCategory() == null ? null : article.getCategory().getId(),
                article.getTags().stream().map(Tag::getId).toList(),
                article.getProjects().stream().map(Project::getId).toList(),
                article.getStatus(),
                article.isFeatured(),
                Times.toOffset(article.getPublishedAt()),
                Times.toOffset(article.getCreatedAt()),
                Times.toOffset(article.getUpdatedAt())
        );
    }

    public Dtos.SocialLinkResponse social(SocialLink link) {
        return new Dtos.SocialLinkResponse(
                link.getId(),
                link.getPlatform(),
                link.getLabel(),
                link.getValue(),
                link.getUrl(),
                link.isVisible(),
                link.getSortOrder()
        );
    }

    public Dtos.ProfileResponse profile(SiteProfile profile, boolean visibleOnly) {
        List<Dtos.SocialLinkResponse> links = profile.getSocialLinks().stream()
                .filter(link -> !visibleOnly || link.isVisible())
                .sorted(Comparator.comparingInt(SocialLink::getSortOrder))
                .map(this::social)
                .toList();
        return new Dtos.ProfileResponse(
                profile.getId(),
                profile.getSiteName(),
                profile.getDisplayName(),
                profile.getTagline(),
                profile.getBio(),
                profile.getAvatarUrl(),
                profile.getAboutMarkdown(),
                profile.getSeoDescription(),
                links,
                Times.toOffset(profile.getCreatedAt()),
                Times.toOffset(profile.getUpdatedAt())
        );
    }
}
