# lucas.shao Blog API Contract v1.0

This document matches the implemented Spring Boot server in this repository. Frontend: [lucas-shao/lucas-blog-web](https://github.com/lucas-shao/lucas-blog-web).

- Base path: `/api/v1`
- Content type: `application/json; charset=UTF-8` except image upload (`multipart/form-data`)
- Timezone: every timestamp is Asia/Shanghai ISO-8601 with `+08:00`, for example `2026-12-20T14:30:00+08:00`
- IDs: server-generated strings
- Field names: lowerCamelCase
- Optional scalars: `null`
- Empty collections: `[]`

## Envelope

Every JSON API response uses:

```json
{
  "code": "OK",
  "message": "OK",
  "data": {},
  "requestId": "a1b2c3d4e5f6"
}
```

`errors` is omitted when empty. `data` is `null` when there is no payload. Each response also sends `X-Request-Id`.

### HTTP status and business codes

| HTTP | code | When |
|---|---|---|
| 200 / 201 | `OK` | Success / created |
| 400 | `VALIDATION_ERROR` | Invalid params or fields |
| 401 | `INVALID_CREDENTIALS` | Login failed; message is always `账号或密码错误` |
| 401 | `UNAUTHENTICATED` | Missing or expired admin session |
| 403 | `FORBIDDEN` | CSRF or permission failure |
| 404 | `NOT_FOUND` | Missing resource, or draft/offline/hidden public content |
| 409 | `SLUG_CONFLICT` | Duplicate slug |
| 409 | `RESOURCE_IN_USE` | Category or tag still referenced |
| 409 | `INVALID_STATE` | Illegal article/taxonomy state change |
| 413 | `FILE_TOO_LARGE` | Image larger than 5 MB |
| 415 | `UNSUPPORTED_FILE_TYPE` | Not JPG/JPEG/PNG/WebP, or content does not match |
| 429 | `TOO_MANY_REQUESTS` | Login lockout after 5 consecutive failures / IP / 15 minutes |
| 500 | `INTERNAL_ERROR` | Unexpected server error; no stack traces |

### Pagination

Paginated `data`:

```json
{ "items": [], "page": 1, "pageSize": 10, "total": 0, "totalPages": 0 }
```

- `page >= 1`, `1 <= pageSize <= 100`
- Invalid pagination → `400 VALIDATION_ERROR`
- Page beyond the last page → empty `items`

Public article list default `pageSize=10`. Admin article list default `pageSize=20`.

### Slug

`^[a-z0-9]+(?:-[a-z0-9]+)*$`, length 1–100, unique per entity type.

## Auth, CSRF, cookies, CORS

Admin auth is a server session plus cookies.

| Cookie | Flags |
|---|---|
| `LUCASSESSION` | `HttpOnly`, `SameSite=Lax`, `Secure` via `BLOG_COOKIE_SECURE` |
| `XSRF-TOKEN` | readable by JS, `SameSite=Lax` |

Idle timeout: 2 hours. Login success rotates the session id. Logout invalidates the session immediately.

Flow:

1. `GET /api/v1/admin/auth/csrf` (public)
2. Send `X-XSRF-TOKEN: <data.token>` on **every admin write**, including login and logout
3. Send cookies with `credentials: 'include'`

CORS allowlist comes from `BLOG_CORS_ALLOWED_ORIGINS` with `allowCredentials=true`. Documented local origins: `http://localhost:5173`, `http://127.0.0.1:5173`.

## Public endpoints

### `GET /api/v1/health`

```json
{ "status": "UP" }
```

Also available: `/actuator/health`.

### `GET /api/v1/profile`

Site profile plus **visible** social links ordered by `sortOrder`.

```json
{
  "id": "01SITEPROFILEDEFAULT000001",
  "siteName": "卢卡斯少",
  "displayName": "卢卡斯少",
  "tagline": "...",
  "bio": "...",
  "avatarUrl": null,
  "aboutMarkdown": "...",
  "seoDescription": "...",
  "socialLinks": [
    {
      "id": "...",
      "platform": "XIAOHONGSHU",
      "label": "小红书",
      "value": "待配置",
      "url": null,
      "isVisible": true,
      "sortOrder": 10
    }
  ],
  "createdAt": "2026-12-20T00:00:00+08:00",
  "updatedAt": "2026-12-20T00:00:00+08:00"
}
```

`platform`: `XIAOHONGSHU` | `GITHUB` | `EMAIL`.

### `GET /api/v1/articles`

Published articles only. Query:

| Param | Notes |
|---|---|
| `page` | default 1 |
| `pageSize` | default 10 |
| `category` | category slug |
| `tag` | tag slug |
| `project` | project slug |
| `featured` | `true` returns featured only; omitted means no featured filter |

Filters combine with AND. Sort: `publishedAt DESC`, then `id DESC`. List items **exclude** `contentMarkdown` and **include** `readingTimeMinutes`.

```json
{
  "id": "...",
  "title": "...",
  "slug": "...",
  "summary": "...",
  "coverUrl": null,
  "isFeatured": false,
  "publishedAt": "2026-12-20T14:30:00+08:00",
  "updatedAt": "2026-12-20T14:30:00+08:00",
  "readingTimeMinutes": 3,
  "category": { "id": "...", "name": "产品打造日志", "slug": "product-log" },
  "tags": [{ "id": "...", "name": "...", "slug": "..." }],
  "projects": [{ "id": "...", "name": "...", "slug": "...", "summary": "...", "coverUrl": null, "status": "LAUNCHED" }]
}
```

Associated projects are visible projects only.

### `GET /api/v1/articles/{slug}`

Published article only. Draft, offline, or unknown slug → `404 NOT_FOUND`.

Includes `contentMarkdown`, `readingTimeMinutes`, category, tags, visible associated projects with display fields (`productUrl`, `githubUrl`, `techStack`, `articleCount`, ...), and:

- `previousArticle`: the immediately older published article, or `null`
- `nextArticle`: the immediately newer published article, or `null`

Nav object: `{ "id", "title", "slug", "publishedAt" }`.

Reading time is estimated from Markdown: about 400 CJK characters or 200 Latin words per minute, minimum 1.

### `GET /api/v1/categories`

Categories with at least one published article, ordered by `sortOrder`. Includes `articleCount` of published articles.

### `GET /api/v1/tags`

Tags with at least one published article. Includes `articleCount`.

### `GET /api/v1/projects`

Visible projects only (`isVisible=true`), ordered by `sortOrder ASC`, then `createdAt DESC`. Not paginated.

| Param | Notes |
|---|---|
| `featured` | `true` returns featured visible projects |
| `limit` | optional 1–100, used by the homepage |

`articleCount` counts published articles only. Hidden projects never appear, even if featured.

### `GET /sitemap.xml`

Public, no authentication. Returns `application/xml; charset=UTF-8` (not the JSON envelope).

Valid sitemap `urlset` with namespace `http://www.sitemaps.org/schemas/sitemap/0.9`. Includes:

- `/`
- `/articles`
- `/showcase`
- `/about`
- every `PUBLISHED` article at `/articles/{slug}` with `<lastmod>` in Asia/Shanghai ISO-8601 `+08:00` (`updatedAt`, otherwise `publishedAt`)

Drafts, offline articles, hidden items, and admin routes are excluded. Absolute URLs use `BLOG_SITE_ORIGIN` (default `https://lucasshao.com`, trailing slash stripped). Response `Cache-Control` is `public, max-age=300`.

### `GET /rss.xml`

Public RSS 2.0 feed (`application/rss+xml; charset=UTF-8`) of published articles, newest first. Includes channel metadata, `<language>zh-CN</language>`, and `<atom:link rel="self">`. Drafts and offline articles are excluded.

## Admin endpoints

All `/api/v1/admin/**` routes except `GET /admin/auth/csrf` and `POST /admin/auth/login` require an admin session. Writes also require CSRF.

### Auth

| Method | Path | Auth |
|---|---|---|
| GET | `/admin/auth/csrf` | public; returns `{ token, headerName, parameterName }` and sets `XSRF-TOKEN` |
| POST | `/admin/auth/login` | CSRF; body `{ "username", "password" }` |
| GET | `/admin/auth/me` | admin; `{ id, username, lastLoginAt }` — never `passwordHash` |
| POST | `/admin/auth/logout` | admin + CSRF |

### Articles

| Method | Path | Notes |
|---|---|---|
| GET | `/admin/articles` | `status`, `page`, `pageSize`; all statuses |
| POST | `/admin/articles` | creates `DRAFT`; `title` required; HTTP 201 |
| GET | `/admin/articles/{id}` | editor detail including `tagIds`, `projectIds`, `contentMarkdown` |
| PUT | `/admin/articles/{id}` | cannot change `status`; slug locked after first publish |
| POST | `/admin/articles/{id}/publish` | full validation; `publishedAt` set on first publish only |
| POST | `/admin/articles/{id}/offline` | only from `PUBLISHED` |
| DELETE | `/admin/articles/{id}` | only a never-published `DRAFT` |

Publish required fields: `title`, `slug`, `summary`, `contentMarkdown`, `categoryId`. Max 10 tags, max 5 projects.

Saving a `PUBLISHED` article re-runs full publish validation and updates live content without changing `publishedAt`.

Write body:

```json
{
  "title": "...",
  "slug": "my-article",
  "summary": "...",
  "contentMarkdown": "...",
  "coverUrl": null,
  "categoryId": "...",
  "tagIds": [],
  "projectIds": [],
  "isFeatured": false
}
```

Dangerous Markdown/HTML is sanitized on save: `<script>`, `<iframe>`, `on*` handlers, and `javascript:` / `vbscript:` / `data:text/html` links.

### Projects

| Method | Path |
|---|---|
| GET | `/admin/projects` |
| POST | `/admin/projects` |
| GET | `/admin/projects/{id}` |
| PUT | `/admin/projects/{id}` |

No physical delete. `techStack` max 8 items. `status`: `IDEA` | `BUILDING` | `LAUNCHED` | `ARCHIVED`. `isVisible` is independent from `status` and `isFeatured`.

### Categories and tags

| Method | Path |
|---|---|
| GET/POST | `/admin/categories`, `/admin/tags` |
| PUT/DELETE | `/admin/categories/{id}`, `/admin/tags/{id}` |

Admin lists include `articleCount` (all referencing articles). DELETE of a referenced item → `409 RESOURCE_IN_USE`. After a category or tag has been used by any article that has been published at least once, its slug is locked (`409 INVALID_STATE`).

Category write: `{ "name", "slug", "sortOrder" }`  
Tag write: `{ "name", "slug" }`

Seed categories: `product-log` / 产品打造日志, `ai-practice` / AI 实战, `review-thinking` / 复盘与思考.

### Profile (P1)

| Method | Path |
|---|---|
| GET | `/admin/profile` |
| PUT | `/admin/profile` |

Admin GET returns hidden social links as well. PUT replaces profile fields and the ordered `socialLinks` collection.

### Image upload

`POST /api/v1/admin/uploads/images`  
`multipart/form-data`, field `file`.

- JPG / JPEG / PNG / WebP
- Max 5 MB → `413 FILE_TOO_LARGE`
- SVG, spoofed extension/MIME, or undecodable content → `415 UNSUPPORTED_FILE_TYPE`
- Server-generated filename stored under `BLOG_UPLOAD_DIR`
- Public URL under `/uploads/**`

Response `data`: `{ "url", "width", "height", "size", "mimeType" }`

## OpenAPI

- `/v3/api-docs`
- `/swagger-ui.html`

## Seed and bootstrap

Flyway `V1__init_schema.sql` creates tables. Repeatable `R__seed_defaults.sql` inserts default categories and placeholder profile/social links if missing. No admin password is seeded. Bootstrap uses `BLOG_ADMIN_USERNAME` plus `BLOG_ADMIN_PASSWORD_HASH` or `BLOG_ADMIN_PASSWORD` only when no admin exists.
