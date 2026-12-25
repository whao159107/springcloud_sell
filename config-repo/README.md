# config-repo

Config Server 使用的配置文件目录，存放各微服务按环境拆分的配置文件。
文件随主仓库一起托管在远程仓库 `https://github.com/whao159107/springcloud_sell.git` 的 `config-repo/` 子目录中，Config Server 通过 `search-paths: config-repo` 读取。

文件命名遵循 Spring Cloud Config 约定：`{application}-{profile}.yml`，例如 `order-test.yml`。

## 文件列表

| 文件 | 说明 |
|---|---|
| `order.yml` | `order` 服务默认配置 |
| `order-test.yml` | `order` 服务 `test` 环境配置（带 `env: test`） |
| `order-dev.yml` | `order` 服务 `dev` 环境配置（带 `env: dev`、`label: release`、`girl`、`rabbitmq`、`redis`） |
| `product-dev.yml` | `product` 服务 `dev` 环境配置（数据源、JPA、RabbitMQ、Eureka） |
