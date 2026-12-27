# Zuul：路由转发、排除和自定义

> 分支：`wangguan_8.2`
> 对应课程：第 8 章 服务网关 · 8-2 Zuul：路由转发，排除和自定义
> 相关文档：[网关路由转发分析](../doc/GatewayRoute分析.md) | [服务网关和 Zuul](service-gateway-and-zuul.md)

## 1. 本节目标

按 8-2 创建独立的网关模块 `api-gateway`（端口 `9000`），接入 Eureka 与 Config Client，并完成：

1. 路由转发：`/myProduct/**` → `lb://product`，转发时去掉前缀 `/myProduct`；
2. 简洁/自动路由对照：`/product/**` → `lb://product`；
3. 路径排除：禁止外部通过网关访问 `listForOrder`（内部接口）。

> 版本适配：Spring Cloud 2020.0.6 已移除 Netflix Zuul，本节使用 **Spring Cloud Gateway** 实现，
> 与课程 Zuul 配置的对应关系见文末表格。

## 2. 新增 api-gateway 模块

在项目根目录新增 `api-gateway` 模块（Spring Boot 2.5.3 + Spring Cloud 2020.0.6）。

`api-gateway/pom.xml` 主要依赖：

| 依赖 | 作用 |
|---|---|
| `spring-cloud-starter-gateway` | Spring Cloud Gateway 核心（WebFlux + Netty 响应式网关） |
| `spring-cloud-starter-netflix-eureka-client` | 注册到 Eureka，并通过 `lb://product` 按服务名负载均衡 |
| `spring-cloud-config-client` + `spring-cloud-starter-bootstrap` | 从配置中心拉取配置 |
| `spring-boot-starter-actuator` | 暴露网关监控端点 |

启动类 `com.imooc.apigateway.ApiGatewayApplication` 只需 `@SpringBootApplication`：

```java
@SpringBootApplication
public class ApiGatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
```

> 注意：Gateway 基于 WebFlux，不能引入 `spring-boot-starter-web`（Servlet 栈会与 Gateway 冲突）。

## 3. 路由配置

`api-gateway/src/main/resources/bootstrap.yml`：

```yaml
spring:
  application:
    name: api-gateway
  cloud:
    config:
      fail-fast: false
      discovery:
        enabled: true
        service-id: config
      profile: dev
    gateway:
      routes:
        - id: myProduct
          uri: lb://product
          predicates:
            - Path=/myProduct/**
          filters:
            - StripPrefix=1
        - id: product
          uri: lb://product
          predicates:
            - Path=/product/**
          filters:
            - StripPrefix=1
gateway:
  ignored-patterns:
    - /product/product/listForOrder
    - /myProduct/product/listForOrder
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
```

`application.yml` 指定端口与端点暴露：

```yaml
server:
  port: 9000
management:
  endpoints:
    web:
      exposure:
        include: "*"
```

路由说明：

- `id: myProduct`：断言 `Path=/myProduct/**` 命中后，过滤器 `StripPrefix=1` 去掉第一段路径，
  `/myProduct/product/list` 转发为 product 服务的 `/product/list`；
- `uri: lb://product`：通过 LoadBalancer + Eureka 按服务名 `product` 解析实例地址；
- `id: product`：对应课程中 Zuul 按 `serviceId` 自动生成的 `/product/**` 路由（Gateway 需显式配置）。

## 4. 排除路径（忽略规则）

课程使用 `zuul.ignored-patterns` 排除内部接口；Spring Cloud Gateway 没有该配置，这里用自定义实现：

1. `IgnoredPathProperties`：绑定 `gateway.ignored-patterns`；
2. `IgnoredPathFilter`：实现 `GlobalFilter`，优先级 `Ordered.HIGHEST_PRECEDENCE`，
   命中任意规则时直接返回 `404`，不进入后续路由过滤器。

```java
String path = exchange.getRequest().getURI().getPath();
for (String pattern : properties.getIgnoredPatterns()) {
    PathPattern pathPattern = pathPatternParser.parse(pattern);
    if (pathPattern.matches(PathContainer.parsePath(path))) {
        exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
        return exchange.getResponse().setComplete();
    }
}
return chain.filter(exchange);
```

## 5. 启动与测试

启动顺序：`eurkea`（8761）→ `config`（8081）→ `product`（8080）→ `api-gateway`（9000）。

```bash
# 编译
cd api-gateway && mvn -DskipTests compile

# 1. 自定义路由：经网关访问商品列表（转发到 product /product/list）
curl http://localhost:9000/myProduct/product/list

# 2. 简洁/自动路由对照：/product/** 同样转发到 product /product/list
curl http://localhost:9000/product/product/list

# 3. 排除路径：命中 ignored-patterns，返回 404，不转发
curl -X POST http://localhost:9000/myProduct/product/listForOrder \
  -H "Content-Type: application/json" -d '["157875196366160022"]'
```

## 6. Zuul（课程）与 Gateway（本项目）配置对照

| 课程 Zuul 配置 | 本项目 Gateway 配置 |
|---|---|
| `zuul.routes.aaaaa.path: /myProduct/**` + `serviceId: product` | `routes[].id: myProduct` + `Path=/myProduct/**` + `uri: lb://product` |
| 简洁写法 `zuul.routes.product: /myProduct/**` | 路由 `id` 直接使用服务名并显式配置 `Path` 与 `uri` |
| 按 `serviceId` 自动生成 `/product/**` 路由 | 显式配置 `id: product` 的 `Path=/product/**` 路由 |
| `zuul.ignored-patterns` | 自定义 `gateway.ignored-patterns` + `IgnoredPathFilter` |
| `management.security.enabled: false` | Boot 2.5 无 Spring Security 依赖，直接暴露 actuator 端点即可 |

## 7. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `api-gateway/pom.xml` | 网关模块依赖 |
| `api-gateway/src/main/java/com/imooc/apigateway/ApiGatewayApplication.java` | 启动类 |
| `api-gateway/src/main/java/com/imooc/apigateway/config/IgnoredPathProperties.java` | 忽略路径配置 |
| `api-gateway/src/main/java/com/imooc/apigateway/filter/IgnoredPathFilter.java` | 忽略路径全局过滤器 |
| `api-gateway/src/main/resources/bootstrap.yml` | 应用名、配置中心、Eureka、路由与忽略规则 |
| `api-gateway/src/main/resources/application.yml` | 端口 9000 与 actuator 暴露 |
