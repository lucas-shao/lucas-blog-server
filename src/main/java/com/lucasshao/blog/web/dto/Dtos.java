package com.lucasshao.blog.web.dto;

import com.lucasshao.blog.domain.ArticleStatus;
import com.lucasshao.blog.domain.ProjectStatus;
import com.lucasshao.blog.domain.SocialPlatform;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

public final class Dtos {

    private Dtos() {
    }

    public record CsrfResponse(String token, String headerName, String parameterName) {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(max = 128) String password
    ) {
    }

    public record AdminMeResponse(String id, String username, OffsetDateTime lastLoginAt) {
    }

    public record CategorySummary(String id, String name, String slug) {
    }

    public record TagSummary(String id, String name, String slug) {
    }

    public record ProjectSummary(
            String id,
            String name,
            String slug,
            String summary,
            String coverUrl,
            ProjectStatus status
    ) {
    }

    public record ProjectPublicResponse(
            String id,
            String name,
            String slug,
            String summary,
            String coverUrl,
            String productUrl,
            String githubUrl,
            List<String> techStack,
            ProjectStatus status,
            boolean isFeatured,
            int sortOrder,
            OffsetDateTime launchedAt,
            long articleCount
    ) {
    }

    public record ArticleNav(String id, String title, String slug, OffsetDateTime publishedAt) {
    }

    public record ArticleListItem(
            String id,
            String title,
            String slug,
            String summary,
            String coverUrl,
            boolean isFeatured,
            OffsetDateTime publishedAt,
            OffsetDateTime updatedAt,
            int readingTimeMinutes,
            CategorySummary category,
            List<TagSummary> tags,
            List<ProjectSummary> projects
    ) {
    }

    public record ArticleDetailResponse(
            String id,
            String title,
            String slug,
            String summary,
            String contentMarkdown,
            String coverUrl,
            boolean isFeatured,
            OffsetDateTime publishedAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            int readingTimeMinutes,
            CategorySummary category,
            List<TagSummary> tags,
            List<ProjectPublicResponse> projects,
            ArticleNav previousArticle,
            ArticleNav nextArticle
    ) {
    }

    public record CategoryPublicResponse(
            String id,
            String name,
            String slug,
            int sortOrder,
            long articleCount
    ) {
    }

    public record TagPublicResponse(String id, String name, String slug, long articleCount) {
    }

    public record SocialLinkResponse(
            String id,
            SocialPlatform platform,
            String label,
            String value,
            String url,
            boolean isVisible,
            int sortOrder
    ) {
    }

    public record ProfileResponse(
            String id,
            String siteName,
            String displayName,
            String tagline,
            String bio,
            String avatarUrl,
            String aboutMarkdown,
            String seoDescription,
            List<SocialLinkResponse> socialLinks,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record ArticleAdminListItem(
            String id,
            String title,
            String slug,
            ArticleStatus status,
            boolean isFeatured,
            CategorySummary category,
            OffsetDateTime publishedAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record ArticleAdminDetail(
            String id,
            String title,
            String slug,
            String summary,
            String contentMarkdown,
            String coverUrl,
            String categoryId,
            List<String> tagIds,
            List<String> projectIds,
            ArticleStatus status,
            boolean isFeatured,
            OffsetDateTime publishedAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record ArticleWriteRequest(
            @Size(max = 150) String title,
            @Size(max = 100) String slug,
            @Size(max = 300) String summary,
            String contentMarkdown,
            @Size(max = 2048) String coverUrl,
            String categoryId,
            List<String> tagIds,
            List<String> projectIds,
            Boolean isFeatured,
            ArticleStatus status
    ) {
    }

    public record ProjectAdminResponse(
            String id,
            String name,
            String slug,
            String summary,
            String coverUrl,
            String productUrl,
            String githubUrl,
            List<String> techStack,
            ProjectStatus status,
            boolean isVisible,
            boolean isFeatured,
            int sortOrder,
            OffsetDateTime launchedAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            long articleCount
    ) {
    }

    public record ProjectWriteRequest(
            @Size(max = 80) String name,
            @Size(max = 100) String slug,
            @Size(max = 200) String summary,
            @Size(max = 2048) String coverUrl,
            @Size(max = 2048) String productUrl,
            @Size(max = 2048) String githubUrl,
            List<@Size(max = 40) String> techStack,
            ProjectStatus status,
            Boolean isVisible,
            Boolean isFeatured,
            Integer sortOrder,
            OffsetDateTime launchedAt
    ) {
    }

    public record CategoryAdminResponse(
            String id,
            String name,
            String slug,
            int sortOrder,
            long articleCount,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record TagAdminResponse(
            String id,
            String name,
            String slug,
            long articleCount,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record CategoryWriteRequest(
            @NotBlank @Size(max = 30) String name,
            @NotBlank @Size(max = 100) String slug,
            Integer sortOrder
    ) {
    }

    public record TagWriteRequest(
            @NotBlank @Size(max = 30) String name,
            @NotBlank @Size(max = 100) String slug
    ) {
    }

    public record SocialLinkWriteRequest(
            String id,
            @NotNull SocialPlatform platform,
            @NotBlank @Size(max = 50) String label,
            @NotBlank @Size(max = 255) String value,
            @Size(max = 2048) String url,
            Boolean isVisible,
            Integer sortOrder
    ) {
    }

    public record ProfileWriteRequest(
            @NotBlank @Size(max = 80) String siteName,
            @NotBlank @Size(max = 80) String displayName,
            @NotBlank @Size(max = 120) String tagline,
            @NotBlank @Size(max = 300) String bio,
            @Size(max = 2048) String avatarUrl,
            @NotBlank String aboutMarkdown,
            @NotBlank @Size(max = 300) String seoDescription,
            @Valid List<SocialLinkWriteRequest> socialLinks
    ) {
    }

    public record UploadResponse(String url, int width, int height, long size, String mimeType) {
    }

    public record HealthResponse(String status) {
    }
}
