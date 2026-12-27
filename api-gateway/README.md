# api-gateway

基于 Spring Cloud Gateway 的服务网关模块，作为统一入口接入 Eureka 注册中心与 Config Client，实现路由转发、路径排除等能力。

## 技术栈

- Java 8
- Spring Boot 2.5.3
- Spring Cloud 2020.0.6
- Spring Cloud Starter Gateway（Spring Cloud Gateway 3.0.x，WebFlux + Netty）
- Spring Cloud Starter Netflix Eureka Client
- Spring Cloud Config Client（含 bootstrap starter）
- Spring Cloud Starter Bus AMQP（RabbitMQ，用于配置动态刷新）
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

路由与忽略规则自 8-3 起由配置中心下发，定义在 `config-repo/api-gateway-dev.yml`（需同步到配置中心远程仓库 `springcloudmuke_repo`）：

- `/myProduct/**` → `lb://product`，`StripPrefix=1`（`/myProduct/product/list` → product `/product/list`）；
- `/product/**` → `lb://product`，`StripPrefix=1`；
- `gateway.ignored-patterns` 中的路径（`/myProduct/product/listForOrder`、`/product/product/listForOrder`）由 `IgnoredPathFilter` 直接返回 404；
- 配置刷新：`POST http://localhost:8081/actuator/busrefresh`（配置中心广播，经 RabbitMQ），网关侧 `GatewayConfig` 中 `@RefreshScope` 的 `IgnoredPathProperties` 重建，`GatewayProperties` 重绑并由 `RouteRefreshListener` 触发路由缓存刷新；也可 `POST http://localhost:9000/actuator/gateway/refresh` 手动清路由缓存。
- Cookie / Authorization 等请求头默认透传（与 Zuul 默认剥离敏感头相反），需要剥离时可在路由 `filters` 增加 `RemoveRequestHeader`。

## 文档

- [服务网关和 Zuul](docs/guide/service-gateway-and-zuul.md) / [服务网关与 Zuul 理论分析](doc/ServiceGatewayAndZuul理论分析.md)
- [Zuul：路由转发、排除和自定义](docs/guide/zuul-routing-exclude-custom.md) / [网关路由转发分析](doc/GatewayRoute分析.md)
- [Zuul：Cookie 和动态路由](docs/guide/zuul-cookie-dynamic-route.md) / [网关 Cookie 与动态路由分析](doc/GatewayCookieDynamicRoute分析.md)
- [Zuul：路由和高可用小结](docs/guide/zuul-ha-summary.md) / [Zuul 路由与高可用小结分析](doc/GatewayHaSummary分析.md)
- [Zuul：Pre 和 Post 过滤器](docs/guide/zuul-pre-post-filter.md) / [网关 Pre 和 Post 过滤器分析](doc/PrePostFilter分析.md)
- [Zuul：限流](docs/guide/zuul-rate-limit.md) / [网关限流分析](doc/RateLimit分析.md)
- [Zuul 鉴权和添加用户服务](docs/guide/zuul-auth-and-user-service.md) / [网关鉴权与用户服务分析](doc/AuthAndUserService分析.md)
- [完成权限校验（上）](docs/guide/zuul-auth-check-upper.md) / [AuthFilter 权限校验（上）分析](doc/AuthFilter_upper分析.md)
- [完成权限校验（下）](docs/guide/zuul-auth-check-lower.md) / [AuthFilter 权限校验（下）分析](doc/AuthFilter_lower分析.md)
- [Zuul：跨域](docs/guide/zuul-cors.md) / [网关跨域配置分析](doc/CorsConfig分析.md)
