# api-gateway

基于 Spring Cloud Gateway 的服务网关模块，作为统一入口接入 Eureka 注册中心与 Config Client，实现路由转发、路径排除等能力。

## 技术栈

- Java 8
- Spring Boot 2.5.3
- Spring Cloud 2020.0.6
- Spring Cloud Starter Gateway（Spring Cloud Gateway 3.0.x，WebFlux + Netty）
- Spring Cloud Starter Netflix Eureka Client
- Spring Cloud Config Client（含 bootstrap starter）
- Spring Boot Starter Actuator

> 说明：课程第 8 章网关使用 Netflix Zuul；Spring Cloud 2020.0.6 已移除 Zuul，本项目使用官方继任者 Spring Cloud Gateway 实现，概念对照见文档。

## 项目结构

```text
api-gateway
├── pom.xml
├── docs/guide                      # 各节实操文档
├── doc                             # 分析文档与配图（pic/）
└── src/main
    ├── java/com/imooc/apigateway
    │   ├── ApiGatewayApplication.java        # 启动类
    │   ├── config/IgnoredPathProperties.java # 忽略路径配置
    │   └── filter/IgnoredPathFilter.java     # 忽略路径全局过滤器
    └── resources
        ├── bootstrap.yml                     # 应用名、配置中心、Eureka、路由配置
        └── application.yml                   # 端口 9000、actuator 暴露
```

## 构建与运行

环境要求：JDK 8、Maven 3.x；先启动 `eurkea`（8761）、`config`（8081）、`product`（8080）。

```bash
# 编译
mvn -DskipTests compile

# 在 IDEA 中运行 ApiGatewayApplication，或：
mvn spring-boot:run
```

## 路由说明

- `/myProduct/**` → `lb://product`，`StripPrefix=1`（`/myProduct/product/list` → product `/product/list`）；
- `/product/**` → `lb://product`，`StripPrefix=1`；
- `gateway.ignored-patterns` 中的路径（`/myProduct/product/listForOrder`、`/product/product/listForOrder`）由 `IgnoredPathFilter` 直接返回 404。

## 文档

- [服务网关和 Zuul](docs/guide/service-gateway-and-zuul.md) / [服务网关与 Zuul 理论分析](doc/ServiceGatewayAndZuul理论分析.md)
- [Zuul：路由转发、排除和自定义](docs/guide/zuul-routing-exclude-custom.md) / [网关路由转发分析](doc/GatewayRoute分析.md)
