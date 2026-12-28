package com.lucasshao.blog.config;

import java.util.Arrays;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "blog")
public class BlogProperties {

    private String timezone = "Asia/Shanghai";
    private boolean cookieSecure = false;
    private String corsAllowedOrigins = "http://localhost:5173";
    private String uploadDir = "./uploads";
    private String publicUploadBaseUrl = "/uploads";
    private String siteOrigin = "https://lucasshao.com";
    private final Admin admin = new Admin();
    private final Login login = new Login();
    private final Spa spa = new Spa();
    private final IndexNow indexNow = new IndexNow();

    public List<String> corsOriginList() {
        return Arrays.stream(corsAllowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public boolean isCookieSecure() {
        return cookieSecure;
    }

    public void setCookieSecure(boolean cookieSecure) {
        this.cookieSecure = cookieSecure;
    }

    public String getCorsAllowedOrigins() {
        return corsAllowedOrigins;
    }

    public void setCorsAllowedOrigins(String corsAllowedOrigins) {
        this.corsAllowedOrigins = corsAllowedOrigins;
    }

    public String getUploadDir() {
        return uploadDir;
    }

    public void setUploadDir(String uploadDir) {
        this.uploadDir = uploadDir;
    }

    public String getPublicUploadBaseUrl() {
        return publicUploadBaseUrl;
    }

    public void setPublicUploadBaseUrl(String publicUploadBaseUrl) {
        this.publicUploadBaseUrl = publicUploadBaseUrl;
    }

    public String getSiteOrigin() {
        return siteOrigin;
    }

    public void setSiteOrigin(String siteOrigin) {
        this.siteOrigin = siteOrigin;
    }

    public String normalizedSiteOrigin() {
        String origin = siteOrigin == null || siteOrigin.isBlank() ? "https://lucasshao.com" : siteOrigin.trim();
        while (origin.endsWith("/")) {
            origin = origin.substring(0, origin.length() - 1);
        }
        return origin;
    }

    public Admin getAdmin() {
        return admin;
    }

    public Login getLogin() {
        return login;
    }

    public Spa getSpa() {
        return spa;
    }

    public IndexNow getIndexNow() {
        return indexNow;
    }

    public static class Admin {
        private String username = "";
        private String passwordHash = "";
        private String password = "";

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPasswordHash() {
            return passwordHash;
        }

        public void setPasswordHash(String passwordHash) {
            this.passwordHash = passwordHash;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }

    public static class Login {
        private int maxFailures = 5;
        private int lockMinutes = 15;

        public int getMaxFailures() {
            return maxFailures;
        }

        public void setMaxFailures(int maxFailures) {
            this.maxFailures = maxFailures;
        }

        public int getLockMinutes() {
            return lockMinutes;
        }

        public void setLockMinutes(int lockMinutes) {
            this.lockMinutes = lockMinutes;
        }
    }

    public static class Spa {
        private String indexUrl = "";
        private String indexPath = "";
        private int cacheTtlSeconds = 30;

        public String getIndexUrl() {
            return indexUrl;
        }

        public void setIndexUrl(String indexUrl) {
            this.indexUrl = indexUrl;
        }

        public String getIndexPath() {
            return indexPath;
        }

        public void setIndexPath(String indexPath) {
            this.indexPath = indexPath;
        }

        public int getCacheTtlSeconds() {
            return cacheTtlSeconds;
        }

        public void setCacheTtlSeconds(int cacheTtlSeconds) {
            this.cacheTtlSeconds = cacheTtlSeconds;
        }
    }

    public static class IndexNow {
        private String key = "";
        private String endpoint = "https://api.indexnow.org/indexnow";

        public String getKey() {
            return key;
        }

        public void setKey(String key) {
            this.key = key;
        }

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public boolean enabled() {
            return key != null && !key.isBlank();
        }

        public String normalizedKey() {
            return key == null ? "" : key.trim();
        }
    }
}
