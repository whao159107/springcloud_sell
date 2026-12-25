# product

基于 Spring Cloud Netflix Eureka 的商品服务模块，作为微服务客户端接入 Eureka 注册中心，实现服务注册与发现。

## 技术栈

- Java 8
- Spring Boot 2.5.3
- Spring Cloud 2020.0.6
- Spring Cloud Starter Netflix Eureka Client
- Spring Cloud Config Client（含 bootstrap starter）
- Spring Boot Starter AMQP（RabbitMQ）
- Spring Boot Starter Web

## 项目结构

```text
product
├── pom.xml
└── src
    ├── main
    │   ├── java
    │   │   └── com/imooc/product
    │   │       └── ProductApplication.java   # 启动类
    │   └── resources
    │       └── application.yml               # Eureka 客户端配置
    └── test
        └── java
            └── com/imooc/product
                └── ProductApplicationTests.java
```

## 构建与运行

环境要求：JDK 8、Maven 3.x，以及已启动的 Eureka 服务端（默认 `http://localhost:8761`）。

```bash
# 编译
mvn clean compile

# 打包
mvn clean package

# 运行
mvn spring-boot:run
```

## 说明

- 引入 `spring-cloud-starter-netflix-eureka-client` 依赖，类路径存在该 starter 时客户端会自动向 Eureka 注册。
- 引入 `spring-boot-starter-web` 依赖，提供 `RestTemplate` 供 Eureka 客户端作为 HTTP 客户端使用，同时提供 Web 服务能力。
- 配置位于 `src/main/resources/application.yml`：
  - `spring.application.name: product`：注册到 Eureka 的服务名为 `product`；
  - `spring.datasource.*`：MySQL 数据源配置（数据库 `SpringCloud_Sell`，地址 `127.0.0.1`，账号 `root/123456`，驱动 `com.mysql.cj.jdbc.Driver`，含 `serverTimezone=Asia/Shanghai`）；
  - `spring.jpa.show-sql: true`：控制台打印 SQL；
  - `eureka.client.service-url.defaultZone: http://localhost:8761/eureka/`：注册中心地址；
  - `server.port: 8081`：服务监听 `8081` 端口，与 `client` 模块默认的 `8080` 端口互不冲突，可同时启动。
- 启动前请先启动 `eurkea` 模块，并确保本地 MySQL 已创建 `SpringCloud_Sell` 数据库。
- 当前未缩短心跳与租约时间，使用默认值（心跳 30 秒、租约 90 秒）；如需本地开发快速感知实例下线，可参考 `client/application.yml` 中的 `eureka.instance` 配置。
- `pom.xml` 中 `spring-boot-maven-plugin` 配置了 `<skip>true</skip>`，命令行执行 `mvn spring-boot:run` 会被跳过；可在 IDEA 中直接运行 `ProductApplication`，或移除该配置（临时覆盖可加 `-Dspring-boot.run.skip=false`）。

## 文档

- [product 商品服务 API 文档（含 Postman 示例）](docs/product-api.md)
- [ResultVOUtil 响应结果工具类说明](docs/result-voutil.md)
- [Product 接入 Config Client 与 MQ 发送（上）](docs/guide/config-client-mq-upper.md)
- [Product 扣库存与 MQ 发送（上）分析](doc/ProductStockMQ_upper分析.md)
- [Product 接入 Config Client 与 MQ 发送说明](docs/guide/use-config-client-mq.md)
- [Product 扣库存与消息发送分析](doc/ProductStockMessage分析.md)
