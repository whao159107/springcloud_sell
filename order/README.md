# order

基于 Spring Cloud Netflix Eureka 的订单服务模块，作为微服务客户端接入 Eureka 注册中心，接入 Spring Web、Spring Data JPA 与 MySQL，为后续订单业务开发做准备。

## 技术栈

- Java 8
- Spring Boot 2.4.2
- Spring Cloud 2020.0.6
- Spring Cloud Starter Netflix Eureka Client
- Spring Boot Starter Web
- Spring Boot Starter Data JPA
- MySQL Connector/J
- Lombok

## 项目结构

```text
order
├── pom.xml
├── docs
│   ├── order-module-config.md                    # 模块配置说明
│   ├── order-data-layer.md                       # 数据层（实体、仓储、枚举与测试）说明
│   └── order-create-flow.md                      # 下单流程（DTO、服务层、控制器）说明
└── src
    ├── main
    │   ├── java
    │   │   └── com/imooc/order
    │   │       └── OrderApplication.java         # 启动类
    │   └── resources
    │       └── application.yml                   # 数据源、Eureka、端口配置
    └── test
        └── java
            └── com/imooc/order
                └── OrderApplicationTests.java    # 上下文加载测试
```

## 构建与运行

环境要求：JDK 8、Maven 3.x，以及已启动的 Eureka 服务端（默认 `http://localhost:8761`）和本地 MySQL。

```bash
# 编译
mvn clean compile

# 打包
mvn clean package
```

在 IDEA 中直接运行 `OrderApplication` 启动服务（`pom.xml` 中 `spring-boot-maven-plugin` 配置了 `<skip>true</skip>`，命令行 `mvn spring-boot:run` 会被跳过；如需命令行运行可移除该配置，或加 `-Dspring-boot.run.skip=false`）。

## 配置说明

配置位于 `src/main/resources/application.yml`：

- `spring.application.name: order`：注册到 Eureka 的服务名为 `order`；
- `spring.datasource.*`：MySQL 数据源配置（数据库 `SpringCloud_Sell`，地址 `127.0.0.1:3306`，账号 `root/123456`，驱动 `com.mysql.cj.jdbc.Driver`，含 `serverTimezone=Asia/Shanghai`）；
- `eureka.client.service-url.defaultZone: http://localhost:8761/eureka/`：注册中心地址；
- `server.port: 8082`：服务监听 `8082` 端口，避开 `client`（8080）与 `product`（8081）。

## 启动前提

- 先启动 `eurkea` 模块（`8761` 端口）；
- 本地 MySQL 已启动，并存在 `SpringCloud_Sell` 数据库；
- 浏览器访问 `http://localhost:8761`，控制台应出现 `ORDER` 服务实例。

## 文档

- [order 模块配置说明](docs/order-module-config.md)
- [order 订单数据层说明](docs/order-data-layer.md)
- [order 下单流程说明](docs/order-create-flow.md)
- [下单流程 API 文档（含 Postman 示例）](docs/order-api.md)
- [ClientController.getProductMsg 函数分析](doc/ClientController_getProductMsg分析.md)
- [ClientController.getProductList 函数分析](doc/ClientController_getProductList分析.md)
- [ClientController.productDecreaseStock 函数分析](doc/ClientController_productDecreaseStock分析.md)
- [OrderServiceImpl.create 函数分析](doc/OrderServiceImpl_create分析.md)
