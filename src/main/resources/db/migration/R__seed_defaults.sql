INSERT INTO categories (id, name, slug, sort_order, created_at, updated_at)
SELECT '01CATPRODUCTLOG00000000001', '产品打造日志', 'product-log', 10, TIMESTAMP '2026-12-20 00:00:00', TIMESTAMP '2026-12-20 00:00:00'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE id = '01CATPRODUCTLOG00000000001' OR slug = 'product-log');

INSERT INTO categories (id, name, slug, sort_order, created_at, updated_at)
SELECT '01CATAIPRACTICE00000000002', 'AI 实战', 'ai-practice', 20, TIMESTAMP '2026-12-20 00:00:00', TIMESTAMP '2026-12-20 00:00:00'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE id = '01CATAIPRACTICE00000000002' OR slug = 'ai-practice');

INSERT INTO categories (id, name, slug, sort_order, created_at, updated_at)
SELECT '01CATREVIEWTHINK0000000003', '复盘与思考', 'review-thinking', 30, TIMESTAMP '2026-12-20 00:00:00', TIMESTAMP '2026-12-20 00:00:00'
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE id = '01CATREVIEWTHINK0000000003' OR slug = 'review-thinking');

INSERT INTO site_profiles (
    id, site_name, display_name, tagline, bio, avatar_url, about_markdown, seo_description, created_at, updated_at
)
SELECT
    '01SITEPROFILEDEFAULT000001',
    'lucas.shao',
    '卢卡斯少',
    '一人公司 × AI 产品实战，记录从想法到上线的全过程。',
    '独立开发者，持续用 AI 打造真实产品，并公开记录实践过程。',
    NULL,
    '这里是 lucas.shao 的个人站点。公开资料可在后台「站点资料」中更新。',
    'lucas.shao 个人博客与产品作品集，记录 AI 产品从想法到上线的全过程。',
    TIMESTAMP '2026-12-20 00:00:00',
    TIMESTAMP '2026-12-20 00:00:00'
WHERE NOT EXISTS (SELECT 1 FROM site_profiles WHERE id = '01SITEPROFILEDEFAULT000001');

INSERT INTO social_links (id, profile_id, platform, label, link_value, url, is_visible, sort_order)
SELECT '01SOCIALXHS000000000000001', '01SITEPROFILEDEFAULT000001', 'XIAOHONGSHU', '小红书', '待配置', NULL, TRUE, 10
WHERE NOT EXISTS (SELECT 1 FROM social_links WHERE id = '01SOCIALXHS000000000000001');

INSERT INTO social_links (id, profile_id, platform, label, link_value, url, is_visible, sort_order)
SELECT '01SOCIALGITHUB000000000002', '01SITEPROFILEDEFAULT000001', 'GITHUB', 'GitHub', 'lucas-shao', 'https://github.com/lucas-shao', TRUE, 20
WHERE NOT EXISTS (SELECT 1 FROM social_links WHERE id = '01SOCIALGITHUB000000000002');

INSERT INTO social_links (id, profile_id, platform, label, link_value, url, is_visible, sort_order)
SELECT '01SOCIALEMAIL0000000000003', '01SITEPROFILEDEFAULT000001', 'EMAIL', '邮箱', 'contact@example.com', 'mailto:contact@example.com', TRUE, 30
WHERE NOT EXISTS (SELECT 1 FROM social_links WHERE id = '01SOCIALEMAIL0000000000003');
