# AWS 单机生产部署

目标：Ubuntu 24.04，Lightsail 2GB 或 EC2 `t3.small` / `t4g.small`。正式域名 `https://lucasshao.com`，`www.lucasshao.com` 301 跳转到主域名。

前端仓库默认 `main`。如果 `lucas-blog-web` 的可构建代码还在功能分支，先把 `WEB_REPO_REF` 改成该分支，或设置 `WEB_CONTEXT` 指向本地前端目录。

## 1. 创建实例

1. 登录 AWS，创建 Ubuntu 24.04 实例（Lightsail 2GB，或 EC2 `t3.small` / `t4g.small`）。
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

- 如缺失则安装 Docker Engine 与 Compose 插件
- 首次生成 `.env.prod`（权限 `600`）和随机数据库密码
- 交互式询问管理员账号密码；非交互环境会生成随机密码并写入 `.admin-initial-password`
- 构建 `backend` / `web`，启动 `postgres`、`backend`、`web`、`caddy`
- 检查后端健康状态

首次登录后台：`https://lucasshao.com/admin/login`。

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
cd ~/lucas-blog-server
git pull
cd deploy/aws
./deploy.sh
```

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
