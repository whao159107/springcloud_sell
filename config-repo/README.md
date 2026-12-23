# config-repo

Config Server 使用的配置文件仓库，存放各微服务按环境拆分的配置文件。

文件命名遵循 Spring Cloud Config 约定：`{application}-{profile}.yml`，例如 `order-test.yml`。

## 文件列表

| 分支 | 文件 | 说明 |
|---|---|---|
| master | `order.yml` | `order` 服务默认配置 |
| master | `order-test.yml` | `order` 服务 `test` 环境配置（视频中带 `env: test`） |
| release | `order-dev.yml` | `order` 服务 `dev` 环境配置，视频中带 `env: dev`、`label: release` |
