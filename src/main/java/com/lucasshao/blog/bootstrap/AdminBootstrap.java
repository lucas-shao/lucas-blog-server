package com.lucasshao.blog.bootstrap;

import com.lucasshao.blog.common.Ids;
import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.config.BlogProperties;
import com.lucasshao.blog.domain.AdminUser;
import com.lucasshao.blog.repo.AdminUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AdminUserRepository adminUserRepository;
    private final BlogProperties properties;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrap(
            AdminUserRepository adminUserRepository,
            BlogProperties properties,
            PasswordEncoder passwordEncoder
    ) {
        this.adminUserRepository = adminUserRepository;
        this.properties = properties;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (adminUserRepository.count() > 0) {
            return;
        }
        String username = trimToNull(properties.getAdmin().getUsername());
        String passwordHash = trimToNull(properties.getAdmin().getPasswordHash());
        String password = trimToNull(properties.getAdmin().getPassword());
        if (username == null) {
            log.warn("No admin account exists and BLOG_ADMIN_USERNAME is not set; admin login is unavailable until bootstrap.");
            return;
        }
        if (passwordHash == null && password == null) {
            log.warn("No admin account exists and neither BLOG_ADMIN_PASSWORD_HASH nor BLOG_ADMIN_PASSWORD is set.");
            return;
        }
        AdminUser admin = new AdminUser();
        admin.setId(Ids.ulid());
        admin.setUsername(username);
        admin.setPasswordHash(passwordHash != null ? passwordHash : passwordEncoder.encode(password));
        admin.setEnabled(true);
        admin.setCreatedAt(Times.nowLocal());
        admin.setUpdatedAt(Times.nowLocal());
        adminUserRepository.save(admin);
        log.info("Bootstrapped admin account username={}", username);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
