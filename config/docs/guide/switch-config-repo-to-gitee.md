# 配置仓库迁移至 Gitee 说明

> 分支：`peizhi_6.3`
> 对应课程：第 6 章 统一配置中心 · 配置仓库迁移补充

## 1. 变更概述

将 Config Server 的远程配置仓库从 GitHub 迁移到 Gitee 公开仓库：

- 原仓库：`https://github.com/whao159107/springcloud_sell.git`（配置文件位于 `config-repo/` 子目录）
- 新仓库：`https://gitee.com/wubey/springcloudmuke_repo.git`（配置文件直接位于仓库根目录）

新仓库为公开仓库，无需配置 `username` / `password`，且国内访问更稳定，不再需要为 JGit 配置 GitHub 代理。

## 2. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `config/src/main/resources/application.yml` | 修改 | `git.uri` 改为 Gitee 地址；删除 `search-paths: config-repo` |
| `config/README.md` | 修改 | 更新配置仓库地址与目录说明，新增本文档链接 |
| `config/docs/guide/switch-config-repo-to-gitee.md` | 新增 | 本文档 |

### 2.1 application.yml

```yaml
spring:
  application:
    name: config
  cloud:
    config:
      server:
        git:
          uri: https://gitee.com/wubey/springcloudmuke_repo.git
          default-label: master
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
server:
  port: 8081
```

关键点：

- **`uri`**：改成 Gitee 仓库地址 `https://gitee.com/wubey/springcloudmuke_repo.git`。
- **删除 `search-paths: config-repo`**：新仓库中 `order.yml`、`order-dev.yml`、`order-test.yml` 直接放在仓库根目录，没有 `config-repo/` 子目录；如果保留原来的 `search-paths: config-repo`，Config Server 会去不存在的子目录查找，导致返回空配置。
- **`default-label: master`**：保持读取 `master` 分支，与 Gitee 仓库默认分支一致。

### 2.2 Gitee 仓库目录结构

```text
springcloudmuke_repo/
├── README.md
├── order.yml
├── order-dev.yml
└── order-test.yml
```

## 3. 验证方式

1. 启动 `eurkea`（`8761`）；
2. 重启 `config` 模块（`8081`）；
3. 访问配置接口：

```bash
curl http://localhost:8081/order-dev.yml
curl http://localhost:8081/order/dev
curl http://localhost:8081/order-test.yml
curl http://localhost:8081/order/default
```

返回对应的 YAML/JSON 配置内容，且 `propertySources` 中仓库地址为 Gitee 地址，即迁移成功。

## 4. 注意事项

- Gitee 仓库是公开仓库，无需配置 `username`、`password`；如为私有仓库才需要凭据。
- 如果此前使用 GitHub 仓库时 Config Server 已在本地缓存克隆结果，切换后如出现读取旧配置或异常，可清理系统临时目录下的 `config-repo-*` 缓存目录后重启。
- 使用 Gitee 国内仓库通常不需要 JGit 代理参数；如果仍配置了 GitHub 用的 `-Dhttp.proxyHost` 等 VM options，可去掉。
- 当前 Gitee 仓库内容对应 `peizhi_6.3` 版本的配置（`order.yml`、`order-dev.yml`、`order-test.yml`）；后续章节新增的 `girl`、`rabbitmq`、`redis`、`product-dev.yml` 等配置需同步推送到 Gitee 仓库后，Config Server 才能下发。
- 其他分支（`master`、`yibuxiaoxi_7.x` 等）的 `config/application.yml` 在合并本变更后同样指向 Gitee；如未合并仍指向 GitHub。
