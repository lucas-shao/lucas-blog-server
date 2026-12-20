CREATE TABLE IF NOT EXISTS admins (
    id VARCHAR(32) PRIMARY KEY,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    last_login_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_admins_username UNIQUE (username)
);

CREATE TABLE IF NOT EXISTS categories (
    id VARCHAR(32) PRIMARY KEY,
    name VARCHAR(30) NOT NULL,
    slug VARCHAR(100) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_categories_name UNIQUE (name),
    CONSTRAINT uk_categories_slug UNIQUE (slug)
);

CREATE TABLE IF NOT EXISTS tags (
    id VARCHAR(32) PRIMARY KEY,
    name VARCHAR(30) NOT NULL,
    slug VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_tags_name UNIQUE (name),
    CONSTRAINT uk_tags_slug UNIQUE (slug)
);

CREATE TABLE IF NOT EXISTS projects (
    id VARCHAR(32) PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    slug VARCHAR(100) NOT NULL,
    summary VARCHAR(200) NOT NULL,
    cover_url VARCHAR(2048),
    product_url VARCHAR(2048),
    github_url VARCHAR(2048),
    tech_stack TEXT,
    status VARCHAR(20) NOT NULL,
    is_visible BOOLEAN NOT NULL DEFAULT FALSE,
    is_featured BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    launched_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_projects_slug UNIQUE (slug)
);

CREATE TABLE IF NOT EXISTS articles (
    id VARCHAR(32) PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    slug VARCHAR(100),
    summary VARCHAR(300),
    content_markdown TEXT,
    cover_url VARCHAR(2048),
    category_id VARCHAR(32),
    status VARCHAR(20) NOT NULL,
    is_featured BOOLEAN NOT NULL DEFAULT FALSE,
    published_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_articles_slug UNIQUE (slug),
    CONSTRAINT fk_articles_category FOREIGN KEY (category_id) REFERENCES categories (id)
);

CREATE TABLE IF NOT EXISTS article_tags (
    article_id VARCHAR(32) NOT NULL,
    tag_id VARCHAR(32) NOT NULL,
    PRIMARY KEY (article_id, tag_id),
    CONSTRAINT fk_article_tags_article FOREIGN KEY (article_id) REFERENCES articles (id) ON DELETE CASCADE,
    CONSTRAINT fk_article_tags_tag FOREIGN KEY (tag_id) REFERENCES tags (id)
);

CREATE TABLE IF NOT EXISTS article_projects (
    article_id VARCHAR(32) NOT NULL,
    project_id VARCHAR(32) NOT NULL,
    PRIMARY KEY (article_id, project_id),
    CONSTRAINT fk_article_projects_article FOREIGN KEY (article_id) REFERENCES articles (id) ON DELETE CASCADE,
    CONSTRAINT fk_article_projects_project FOREIGN KEY (project_id) REFERENCES projects (id)
);

CREATE TABLE IF NOT EXISTS site_profiles (
    id VARCHAR(32) PRIMARY KEY,
    site_name VARCHAR(80) NOT NULL,
    display_name VARCHAR(80) NOT NULL,
    tagline VARCHAR(120) NOT NULL,
    bio VARCHAR(300) NOT NULL,
    avatar_url VARCHAR(2048),
    about_markdown TEXT NOT NULL,
    seo_description VARCHAR(300) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS social_links (
    id VARCHAR(32) PRIMARY KEY,
    profile_id VARCHAR(32) NOT NULL,
    platform VARCHAR(32) NOT NULL,
    label VARCHAR(50) NOT NULL,
    link_value VARCHAR(255) NOT NULL,
    url VARCHAR(2048),
    is_visible BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT fk_social_links_profile FOREIGN KEY (profile_id) REFERENCES site_profiles (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_articles_status_published_at ON articles (status, published_at);
CREATE INDEX IF NOT EXISTS idx_articles_category_id ON articles (category_id);
CREATE INDEX IF NOT EXISTS idx_projects_visible_sort ON projects (is_visible, sort_order);
CREATE INDEX IF NOT EXISTS idx_social_links_profile_sort ON social_links (profile_id, sort_order);
