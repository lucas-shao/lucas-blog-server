# lucas-blog-server

Spring Boot 3 / Java 21 API for the [lucas.shao](https://github.com/lucas-shao/lucas-blog-web) personal blog and product showcase.

All business timestamps use **Asia/Shanghai (`+08:00`)**. JSON APIs live under `/api/v1` and always return:

```json
{ "code": "OK", "message": "OK", "data": {}, "requestId": "..." }
```

See [`docs/api-contract-v1.0.md`](docs/api-contract-v1.0.md) for the frontend integration contract.

## Requirements

- Java 21
- No local Maven install required (`./mvnw`)
- PostgreSQL 16 for real environments
- Tests use H2 in PostgreSQL compatibility mode and do **not** require Docker

## Local startup

```bash
cp .env.example .env
# edit secrets, then export them or pass them as environment variables

export SPRING_PROFILES_ACTIVE=dev
export BLOG_DB_URL=jdbc:postgresql://localhost:5432/lucas_blog
export BLOG_DB_USERNAME=lucas_blog
export BLOG_DB_PASSWORD=change-me
export BLOG_ADMIN_USERNAME=lucas
export BLOG_ADMIN_PASSWORD='replace-with-a-strong-password'
export BLOG_COOKIE_SECURE=false
export BLOG_CORS_ALLOWED_ORIGINS=http://localhost:5173,http://127.0.0.1:5173
export BLOG_UPLOAD_DIR=./uploads

./mvnw spring-boot:run
```

Health check: `GET http://localhost:8080/api/v1/health`  
Sitemap: `GET http://localhost:8080/sitemap.xml`  
RSS: `GET http://localhost:8080/rss.xml`  
OpenAPI: `http://localhost:8080/v3/api-docs` and `http://localhost:8080/swagger-ui.html`

AWS single-host production deploy: [`deploy/aws/README-AWS.md`](deploy/aws/README-AWS.md)

## Admin bootstrap

There is **no default public admin password**.

On startup, if the `admins` table is empty:

1. `BLOG_ADMIN_USERNAME` is required
2. Prefer `BLOG_ADMIN_PASSWORD_HASH` (BCrypt)
3. Or set `BLOG_ADMIN_PASSWORD`; it is hashed with BCrypt only during this first bootstrap

Generate a hash:

```bash
./mvnw -q -DskipTests exec:java \
  -Dexec.mainClass=com.lucasshao.blog.tools.BcryptHashTool \
  -Dexec.args="YourStrongPassword"
```

Existing admin passwords are never overwritten by these variables.

## Auth flow for the frontend

1. `GET /api/v1/admin/auth/csrf` — read `data.token` and keep the `XSRF-TOKEN` cookie
2. `POST /api/v1/admin/auth/login` with `credentials: 'include'` and header `X-XSRF-TOKEN`
3. Subsequent admin writes send the session cookie (`LUCASSESSION`) and `X-XSRF-TOKEN`
4. `POST /api/v1/admin/auth/logout` invalidates the session immediately

Session cookie: `HttpOnly`, `SameSite=Lax`, idle timeout 2 hours. `Secure` is controlled by `BLOG_COOKIE_SECURE` (default `false` in local/dev, `true` in `prod`).

Five consecutive login failures from the same client IP lock that IP for 15 minutes (`429 TOO_MANY_REQUESTS`). Invalid credentials always return `账号或密码错误`.

## Tests

```bash
./mvnw clean test
bash deploy/aws/test-deploy.sh
bash deploy/aws/test-update.sh
bash deploy/aws/test-healthcheck.sh
bash deploy/aws/test-resolve-deploy-target.sh
```

## Daily production healthcheck

`.github/workflows/daily-healthcheck.yml` runs hourly from 08:17 through 23:17 UTC+8 (`cron: 17 0-15 * * *` UTC) and stays quiet from 00:00 through 07:59 UTC+8. It can also be started with `workflow_dispatch`. It executes `deploy/aws/healthcheck.sh`.

The script checks the homepage, `/api/v1/health`, the public article list at `/api/v1/articles`, a representative article page, the TLS certificate for `lucasshao.com`, and the latest completed `Deploy` workflow on `main` for this repository and `lucas-shao/lucas-blog-web`. Healthy runs exit 0 and do **not** call the webhook. Any anomaly is posted once as JSON to the Grok Bot webhook, then the workflow exits non-zero.

Configure these repository secrets before relying on alerts:

| Secret | Required | Purpose |
|---|---|---|
| `ALERT_WEBHOOK_URL` | Yes, to deliver anomaly alerts | Grok Bot webhook URL |
| `ALERT_WEBHOOK_SECRET` | Yes, to deliver anomaly alerts | Bearer token for the webhook |
| `CROSS_REPO_GH_TOKEN` | Optional | Read `lucas-blog-web` Actions if the default token cannot |

`GITHUB_TOKEN` is provided automatically. `lucas-blog-web` is currently public, so the workflow tries to read its Deploy runs with `GITHUB_TOKEN` and falls back to an unauthenticated GitHub API request. If GitHub returns 401/403/404 for `lucas-blog-web`, the script logs that permission gap instead of swallowing it. That log line is not treated as a site outage, so a healthy site still produces zero alerts.

## Docker

```bash
docker compose up --build
```

This starts PostgreSQL, the API, a persistent database volume, and a persistent upload volume mounted at `/data/uploads`.

## Environment variables

| Variable | Purpose |
|---|---|
| `BLOG_DB_URL` / `BLOG_DB_USERNAME` / `BLOG_DB_PASSWORD` | PostgreSQL connection |
| `BLOG_ADMIN_USERNAME` | Bootstrap admin username |
| `BLOG_ADMIN_PASSWORD_HASH` | Preferred bootstrap BCrypt hash |
| `BLOG_ADMIN_PASSWORD` | Optional bootstrap plaintext, hashed once |
| `BLOG_COOKIE_SECURE` | Session/CSRF cookie `Secure` flag |
| `BLOG_CORS_ALLOWED_ORIGINS` | Comma-separated CORS allowlist |
| `BLOG_UPLOAD_DIR` | Persistent image directory |
| `BLOG_PUBLIC_UPLOAD_BASE_URL` | Public URL prefix, default `/uploads` |
| `BLOG_SITE_ORIGIN` | Absolute origin for `/sitemap.xml`, `/rss.xml`, and SEO canonical URLs, default `https://lucasshao.com` |
| `BLOG_SPA_INDEX_URL` | Optional URL of the frontend `index.html` used for SEO HTML, e.g. `http://web/index.html` |
| `BLOG_SPA_INDEX_PATH` | Optional local filesystem path to `index.html`; used before the URL when set |
| `BLOG_SPA_INDEX_CACHE_TTL_SECONDS` | SPA shell cache TTL, default `30` |
| `BLOG_INDEXNOW_KEY` | Optional IndexNow key. Empty disables key-file serving side effects and all outbound IndexNow requests |
| `BLOG_INDEXNOW_ENDPOINT` | Optional IndexNow endpoint, default `https://api.indexnow.org/indexnow` |
| `SPRING_PROFILES_ACTIVE` | `dev`, `prod`, or `test` |

Frontend repository: [lucas-shao/lucas-blog-web](https://github.com/lucas-shao/lucas-blog-web). Local Vite origins `http://localhost:5173` and `http://127.0.0.1:5173` are included in the example allowlist.

## Timezone

JVM default, JDBC session, Hibernate, Jackson, Docker images, and tests all use `Asia/Shanghai`. API timestamps look like `2026-12-20T14:30:00+08:00`.
