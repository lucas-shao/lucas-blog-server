# AWS 单机生产部署

目标：Ubuntu 24.04。默认按 **Lightsail $7/月（1 GB RAM / 2 vCPU / 40 GB SSD）** 调优，也可用于 2 GB Lightsail 或 EC2 `t3.small` / `t4g.small`。正式域名 `https://lucasshao.com`，`www.lucasshao.com` 301 跳转到主域名。

前端仓库默认 `main`。如果 `lucas-blog-web` 的可构建代码还在功能分支，先把 `WEB_REPO_REF` 改成该分支，或设置 `WEB_CONTEXT` 指向本地前端目录。

## 1. 创建实例

1. 登录 AWS，创建 Ubuntu 24.04 实例。起步可用 Lightsail $7/月套餐（1 GB RAM / 2 vCPU / 40 GB SSD）；也可选 2 GB Lightsail 或 EC2 `t3.small` / `t4g.small`。
2. 分配并绑定静态 IP。
3. 使用 SSH 密钥登录，不要把密码写进仓库。

## 2. 开放端口

安全组 / Lightsail 防火墙放行：

- `22`：SSH
- `80`：HTTP（Let's Encrypt 校验与跳转）
- `443`：HTTPS

## 3. 配置 DNS

把下面两条 `A` 记录指向静态 IP：

- `@` → `lucasshao.com`
- `www` → `www.lucasshao.com`

等待解析生效后再申请证书更稳妥；`deploy.sh` 在证书尚未就绪时会先确认容器内部健康检查。

## 4. 一键部署

```bash
git clone https://github.com/lucas-shao/lucas-blog-server.git
cd lucas-blog-server/deploy/aws
./deploy.sh
```

`deploy.sh` 会：

- 若物理内存 < 2 GB 且当前 Swap < 2 GB，自动创建并启用 2 GB `/swapfile`，写入 `/etc/fstab`，并把 `vm.swappiness` 设为 `10`
- 如缺失则安装 Docker Engine 与 Compose 插件
- 首次生成 `.env.prod`（权限 `600`）和随机数据库密码
- 交互式询问管理员账号密码；非交互环境会生成随机密码并写入 `.admin-initial-password`
- **串行构建**：先 `backend`，再 `web`，避免 Maven 与 Vite 同时抢 1 GB 内存
- 使用 `--no-build` 启动 `postgres`、`backend`、`web`、`caddy`
- 检查后端健康状态

首次登录后台：`https://lucasshao.com/admin/login`。

## 4.1 1 GB 内存配置说明

1 GB 机器默认策略：

- 构建：`MAVEN_OPTS=-Xmx512m`，`NODE_OPTIONS=--max-old-space-size=768`，且前后端镜像分开构建
- 运行：JVM `-Xms128m -Xmx384m -XX:+UseSerialGC -XX:MaxMetaspaceSize=128m`，容器上限约 `640m`
- PostgreSQL：`shared_buffers=128MB`、`work_mem=4MB`、`max_connections=40`、`effective_cache_size=256MB`，容器上限约 `256m`
- `web` / `caddy` 分别限制约 `96m` / `64m`

这些值可在 `.env.prod` 中通过 `BLOG_JAVA_TOOL_OPTIONS`、`BLOG_BACKEND_MEM_LIMIT`、`BLOG_DB_MEM_LIMIT`、`BLOG_WEB_MEM_LIMIT`、`BLOG_CADDY_MEM_LIMIT` 覆盖。

## 4.2 以后扩容到 2 GB

1. 在 Lightsail 为当前实例创建 Snapshot。
2. 用该 Snapshot 创建 2 GB 新实例，并把静态 IP / DNS 切过去。
3. 如需提高性能，编辑 `.env.prod`，例如把 `BLOG_JAVA_TOOL_OPTIONS` 调到 `-Xms256m -Xmx768m`，并相应提高 `BLOG_BACKEND_MEM_LIMIT`。
4. 重启：

```bash
cd ~/lucas-blog-server/deploy/aws
docker compose -f docker-compose.prod.yml --env-file .env.prod up -d
```

## 5. 备份、更新与回滚

每日备份（crontab 示例，按 UTC+8 每天 03:15）：

```bash
sudo mkdir -p /var/backups/lucas-blog
sudo crontab -e
```

加入：

```cron
15 3 * * * /home/ubuntu/lucas-blog-server/deploy/aws/backup-db.sh >> /var/log/lucas-blog-backup.log 2>&1
```

脚本会生成 `lucas_blog_YYYYMMDD_HHMMSS.sql.gz`，并删除 14 天前的备份。

更新：

```bash
cd ~/lucas-blog-server/deploy/aws
./update.sh --target backend   # 拉取 origin/main 并重建 backend
./update.sh --target web       # --no-cache 重建 web，拉取前端 main
./update.sh --target all       # 拉取后端，串行重建 backend 与 web
```

`update.sh` 使用 `flock` 串行化部署，避免 1 GB 机器上前后端同时构建。健康检查会轮询 `https://lucasshao.com/api/v1/health` 与 `https://lucasshao.com/`，失败时打印最近容器日志并返回非零状态。

`main` 分支推送会触发 `.github/workflows/deploy.yml`：先跑测试，再 SSH 到 Lightsail 执行 `update.sh --target backend`。也可在 Actions 里手动选择 `backend` / `web` / `all`。需要配置仓库 Secrets：`LIGHTSAIL_HOST`、`LIGHTSAIL_USER`、`LIGHTSAIL_SSH_KEY`。首次启用前，先在服务器上 `git pull`，确保 `deploy/aws/update.sh` 已存在。

回滚到上一版本：

```bash
cd ~/lucas-blog-server
git log --oneline
git checkout <previous-commit>
cd deploy/aws
./deploy.sh
```

恢复数据库（确认文件名后执行）：

```bash
gunzip -c /var/backups/lucas-blog/lucas_blog_YYYYMMDD_HHMMSS.sql.gz \
  | docker compose -f docker-compose.prod.yml --env-file .env.prod exec -T postgres \
    psql -U lucas_blog lucas_blog
```

常用检查：

```bash
curl -fsS https://lucasshao.com/api/v1/health
curl -fsS https://lucasshao.com/sitemap.xml
docker compose -f docker-compose.prod.yml --env-file .env.prod ps
```
