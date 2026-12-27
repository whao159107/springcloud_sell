# order

基于 Spring Cloud Netflix Eureka 的订单服务模块，作为微服务客户端接入 Eureka 注册中心，接入 Spring Web、Spring Data JPA 与 MySQL，为后续订单业务开发做准备。

## 技术栈

- Java 8
- Spring Boot 2.5.3
- Spring Cloud 2020.0.6
- Spring Cloud Starter Netflix Eureka Client
- Spring Cloud Config Client（含 bootstrap starter）
- Spring Cloud Starter Stream Rabbit（Spring Cloud Stream + RabbitMQ Binder）
- Spring Boot Starter AMQP（RabbitMQ）
- Spring Boot Starter Data Redis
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

已接入 Config Client，配置分为本地与配置中心两部分：

- `order/server/src/main/resources/bootstrap.yml`：
  - `spring.application.name: order`：注册到 Eureka 的服务名为 `order`，同时作为配置中心的应用名；
  - `spring.cloud.config.discovery.enabled: true`：通过 Eureka 发现配置中心；
  - `spring.cloud.config.discovery.service-id: config`：配置中心服务名；
  - `spring.cloud.config.profile: dev`：当前启用的配置环境，拉取 `config-repo/order-dev.yml` 与 `order.yml`；
  - `eureka.client.service-url.defaultZone: http://localhost:8761/eureka/`：注册中心地址。
- `order/server/src/main/resources/application.yml`：
  - `server.port: 8082`：服务监听 `8082` 端口，避开 `client`（8080）与 `product`（8081）。
- 数据源（MySQL `SpringCloud_Sell`）、Eureka 等配置由配置中心下发，详见 [Config Client 配置变更说明](docs/guide/configure-config-client.md)。

## 启动前提

- 先启动 `eurkea` 模块（`8761` 端口）；
- 再启动 `config` 配置中心（`8081` 端口），远程 `config-repo/` 中需存在 `order.yml` 与 `order-dev.yml`；
- 本地 MySQL 已启动，并存在 `SpringCloud_Sell` 数据库；
- 浏览器访问 `http://localhost:8761`，控制台应出现 `ORDER` 与 `CONFIG` 服务实例；
- 访问 `http://localhost:8082/env/print`，应返回当前 `profile` 对应的 `env` 值（`dev` 或 `test`）。

## 文档

- [order 模块配置说明](docs/order-module-config.md)
- [Config Client 配置变更说明](docs/guide/configure-config-client.md)
- [order 订单数据层说明](docs/order-data-layer.md)
- [order 下单流程说明](docs/order-create-flow.md)
- [下单流程 API 文档（含 Postman 示例）](docs/order-api.md)
- [ClientController.getProductMsg 函数分析](doc/ClientController_getProductMsg分析.md)
- [EnvController.print 函数分析](doc/EnvController_print分析.md)
- [ClientController.getProductList 函数分析](doc/ClientController_getProductList分析.md)
- [ClientController.productDecreaseStock 函数分析](doc/ClientController_productDecreaseStock分析.md)
- [OrderServiceImpl.create 函数分析](doc/OrderServiceImpl_create分析.md)
- [异步和消息](docs/guide/async-and-message.md) / [理论分析](doc/AsyncAndMessage理论分析.md)
- [RabbitMQ 基本使用（上）](docs/guide/rabbitmq-basic-upper.md) / [MqReceiver.process 分析](doc/MqReceiver_process分析.md)
- [RabbitMQ 基本使用（下）](docs/guide/rabbitmq-basic-lower.md) / [MqReceiver 绑定分析](doc/MqReceiver_binding分析.md)
- [Spring Cloud Stream 使用（上）](docs/guide/stream-upper.md) / [StreamReceiver（上）分析](doc/StreamReceiver_upper分析.md)
- [Spring Cloud Stream 使用（下）](docs/guide/stream-lower.md) / [StreamReceiver（@SendTo）分析](doc/StreamReceiver_sendTo分析.md)
- [使用 Redis 缓存库存](docs/guide/redis-stock-cache.md) / [ProductInfoReceiver Redis 分析](doc/ProductInfoReceiver_redis分析.md)
- [异步扣库存分析（上）](docs/guide/async-stock-deduction-upper.md) / [分析（上）](doc/AsyncStockDeduction_upper分析.md)
- [异步扣库存分析（下）](docs/guide/async-stock-deduction-lower.md) / [分析（下）](doc/AsyncStockDeduction_lower分析.md)
- [RabbitMQ 与 Spring Cloud Stream 使用说明](docs/guide/use-rabbitmq-and-stream.md)
- [异步扣库存分析](docs/guide/async-stock-deduction.md)
- [Order 消息与异步配置刷新分析](doc/OrderMessageFlow分析.md)
- [完结订单接口开发](docs/guide/finish-order.md) / [OrderServiceImpl.finish 函数分析](doc/OrderServiceImpl_finish分析.md)
- [服务容错和 Hystrix](docs/guide/service-fault-tolerance-and-hystrix.md) / [理论分析](doc/ServiceFaultToleranceAndHystrix理论分析.md)
- [触发降级](docs/guide/trigger-fallback.md) / [HystrixController.getProductInfoList 分析](doc/HystrixController_getProductInfoList分析.md)
- [超时设置](docs/guide/timeout-config.md) / [Resilience4j 超时配置分析](doc/Resilience4jConfig_timeout分析.md)
- [探讨断路器模式](docs/guide/circuit-breaker.md) / [断路器模式分析](doc/CircuitBreaker分析.md)
- [使用配置项](docs/guide/use-config-properties.md) / [HystrixProperties 配置项分析](doc/HystrixProperties_useConfig分析.md)
- [feign-hystrix 的使用](docs/guide/feign-circuitbreaker.md) / [ProductClient 与 Feign 降级分析](doc/ProductClient_fallback分析.md)
- [hystrix-dashboard](docs/guide/hystrix-dashboard.md) / [断路器指标与监控分析](doc/HystrixDashboard分析.md)
- [服务追踪（上）](docs/guide/service-tracing-upper.md) / [服务追踪（上）分析](doc/ServiceTracing_upper分析.md)
- [服务追踪（下）](docs/guide/service-tracing-lower.md) / [服务追踪（下）理论分析](doc/ServiceTracing_lower理论分析.md)
