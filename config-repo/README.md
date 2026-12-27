# config-repo

Config Server 使用的配置文件目录，存放各微服务按环境拆分的配置文件。
文件托管在远程配置仓库 `https://gitee.com/wubey/springcloudmuke_repo.git`（根目录），Config Server 直接读取该仓库；本目录为本地副本，修改后需同步到远程配置仓库。

文件命名遵循 Spring Cloud Config 约定：`{application}-{profile}.yml`，例如 `order-test.yml`。

## 文件列表

| 文件 | 说明 |
|---|---|
| `order.yml` | `order` 服务默认配置 |
| `order-test.yml` | `order` 服务 `test` 环境配置（带 `env: test`） |
| `order-dev.yml` | `order` 服务 `dev` 环境配置（带 `env: dev`、`label: release`、`girl`、`rabbitmq`、`redis`） |
| `product-dev.yml` | `product` 服务 `dev` 环境配置（数据源、JPA、RabbitMQ、Eureka） |
| `api-gateway-dev.yml` | `api-gateway` 网关 `dev` 环境配置（Gateway 路由、`gateway.ignored-patterns` 忽略规则） |
| `user-dev.yml` | `user` 用户服务 `dev` 环境配置（数据源、JPA、Redis、Eureka） |
