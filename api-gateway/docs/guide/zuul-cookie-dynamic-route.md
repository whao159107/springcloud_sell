# Zuul：Cookie 和动态路由

> 分支：`wangguan_8.3`
> 对应课程：第 8 章 服务网关 · 8-3 Zuul：Cookie和动态路由
> 相关文档：[Cookie 与动态路由分析](../doc/GatewayCookieDynamicRoute分析.md) | [Zuul：路由转发、排除和自定义](zuul-routing-exclude-custom.md)

## 1. Cookie 透传

### 1.1 课程背景（Zuul）

Zuul 默认把以下请求头视为敏感头，不向后端服务转发：

```java
private Set<String> sensitiveHeaders = new LinkedHashSet<>(
        Arrays.asList("Cookie", "Set-Cookie", "Authorization"));
```

如需让登录态 Cookie 传到下游，需要配置 `zuul.sensitiveHeaders: []`（清空敏感头列表），
课程中在 `ProductController.list` 增加 `HttpServletRequest request` 参数，通过断点查看 `request.getCookies()` 验证。

### 1.2 本项目适配（Spring Cloud Gateway）

Spring Cloud Gateway 的行为与 Zuul 默认值相反：**默认透传全部请求头**，只剥除 hop-by-hop 头
（`Connection`、`Keep-Alive`、`TE`、`Trailer`、`Transfer-Encoding`、`Upgrade`、`Proxy-Authenticate`、`Proxy-Authorization`）。
因此 Cookie、Set-Cookie、Authorization 默认就能到达下游，无需额外放行配置。

如果确实需要像 Zuul 一样剥离敏感头，可以在路由上增加过滤器：

```yaml
filters:
  - StripPrefix=1
  - RemoveRequestHeader=Cookie
  - RemoveRequestHeader=Authorization
```

本节在 `product/.../ProductController.list` 增加 `HttpServletRequest` 参数并打印 Cookie，验证经网关透传后的结果：

```java
@GetMapping("/list")
public ResultVO<ProductVO> list(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
        for (Cookie cookie : cookies) {
            log.info("收到 Cookie：{}={}", cookie.getName(), cookie.getValue());
        }
    }
    ...
}
```

## 2. 动态路由

### 2.1 课程做法（Zuul）

1. 把路由配置从网关本地 `bootstrap.yml` 移到配置仓库（`config-repo/api-gateway-dev.yml`）；
2. 新增 `ZuulConfig`：

```java
@Configuration
public class ZuulConfig {
    @Bean
    @ConfigurationProperties("zuul")
    @RefreshScope
    public ZuulProperties zuulProperties() {
        return new ZuulProperties();
    }
}
```

3. 配置中心刷新后，`ZuulProperties` 重新绑定，新路由生效，无需重启网关。

### 2.2 本项目做法（Spring Cloud Gateway）

1. `api-gateway/pom.xml` 增加 `spring-cloud-starter-bus-amqp`，接入 Spring Cloud Bus；
2. `bootstrap.yml` 移除 8-2 写在本地路由配置，保留应用名、配置中心、Eureka 与 RabbitMQ 连接；
3. 路由与忽略规则移到 `config-repo/api-gateway-dev.yml`（需同步到配置中心远程仓库 `springcloudmuke_repo`）：

```yaml
spring:
  cloud:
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
```

4. 新增 `GatewayConfig`，把自定义忽略规则属性声明为 `@RefreshScope` Bean（对应课程中的 `ZuulConfig`）：

```java
@Configuration
public class GatewayConfig {
    @Bean
    @ConfigurationProperties("gateway")
    @RefreshScope
    public IgnoredPathProperties ignoredPathProperties() {
        return new IgnoredPathProperties();
    }
}
```

> Gateway 自带的路由属性 `GatewayProperties` 会在配置刷新时自动重新绑定，内置的
> `RouteRefreshListener` 监听 `RefreshScopeRefreshedEvent` 并发布 `RefreshRoutesEvent` 刷新路由缓存，
> 因此路由不需要像 Zuul 那样手写刷新 Bean。

### 2.3 刷新链路

```text
修改配置仓库 api-gateway-dev.yml
  → POST http://localhost:8081/actuator/busrefresh（配置中心广播）
  → RabbitMQ topic: springCloudBus
  → api-gateway 收到 RefreshRemoteApplicationEvent
  → ContextRefresher.refresh()
      ├─ EnvironmentChangeEvent → ConfigurationPropertiesRebinder 重新绑定 GatewayProperties / gateway.*
      └─ RefreshScopeRefreshedEvent → RouteRefreshListener 发布 RefreshRoutesEvent
  → CachingRouteLocator 重建路由缓存 → 新路由生效
```

## 3. 验证步骤

前置：RabbitMQ、`eurkea`（8761）、`config`（8081）、`product`（8080）、`api-gateway`（9000）均已启动，
且 `config-repo/api-gateway-dev.yml` 已同步到配置中心远程仓库。

```bash
# 1. Cookie 透传：请求带 Cookie，观察 product 日志输出「收到 Cookie：user=test」
curl -H "Cookie: user=test" http://localhost:9000/myProduct/product/list

# 2. 查看网关当前路由
curl http://localhost:9000/actuator/gateway/routes

# 3. 修改配置仓库中的路由（如新增 order 路由或调整 myProduct 的 Path）后触发刷新
curl -X POST http://localhost:8081/actuator/busrefresh
# 也可只刷新网关自身配置，或直接清空网关路由缓存
curl -X POST http://localhost:9000/actuator/refresh
curl -X POST http://localhost:9000/actuator/gateway/refresh

# 4. 再次查看路由并访问新路径，无需重启网关
curl http://localhost:9000/actuator/gateway/routes
```

## 4. 课程 Zuul 与本项目 Gateway 对照

| 能力 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 默认头处理 | 剥离 Cookie / Set-Cookie / Authorization | 透传所有请求头，仅剥除 hop-by-hop 头 |
| 放行 Cookie | `zuul.sensitiveHeaders: []` | 默认即可；需要剥离时用 `RemoveRequestHeader=Cookie` |
| 动态路由配置位置 | `config-repo/api-gateway-dev.yml` | 同左 |
| 刷新配置 Bean | `ZuulConfig` 中 `@RefreshScope` 的 `ZuulProperties` | `GatewayConfig` 中 `@RefreshScope` 的 `IgnoredPathProperties`；路由由内置 `GatewayProperties` + `RouteRefreshListener` 自动刷新 |
| 刷新触发 | 配置中心 Bus 刷新 | 配置中心 `POST /actuator/busrefresh`，或网关 `/actuator/refresh`、`/actuator/gateway/refresh` |

## 5. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `product/server/src/main/java/com/imooc/product/controller/ProductController.java` | `list` 增加 `HttpServletRequest` 参数并打印 Cookie |
| `api-gateway/pom.xml` | 增加 `spring-cloud-starter-bus-amqp` |
| `api-gateway/src/main/resources/bootstrap.yml` | 路由配置移到配置中心，增加 RabbitMQ 连接 |
| `api-gateway/src/main/java/com/imooc/apigateway/config/GatewayConfig.java` | 声明 `@RefreshScope` 的 `IgnoredPathProperties` Bean |
| `api-gateway/src/main/java/com/imooc/apigateway/config/IgnoredPathProperties.java` | 改为普通属性类，由 `GatewayConfig` 注册 |
| `config-repo/api-gateway-dev.yml` | 网关路由与忽略规则（配置中心下发） |
