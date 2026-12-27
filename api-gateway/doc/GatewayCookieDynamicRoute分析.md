# 网关 Cookie 与动态路由分析

> 所属模块：`api-gateway`、`product`
> 功能：验证请求头（Cookie）经网关透传到下游，并实现配置中心驱动的网关动态路由刷新
> 对应视频：第 8 章 服务网关 · 8-3 Zuul：Cookie和动态路由
> 相关文档：[Zuul：Cookie 和动态路由](../docs/guide/zuul-cookie-dynamic-route.md)

---

## 1. 概述

- 函数定位：
  - Cookie 链路：客户端请求（带 Cookie）→ api-gateway（`NettyRoutingFilter` 转发请求头）→ product `ProductController.list(HttpServletRequest)` → `request.getCookies()`；
  - 动态路由链路：配置仓库改动 → 配置中心 Bus 广播 → api-gateway 配置刷新 → `GatewayProperties` 重新绑定 → `RefreshRoutesEvent` → 路由缓存重建。
- 核心区别：

| 维度 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 默认头处理 | `sensitiveHeaders` 默认含 Cookie、Set-Cookie、Authorization，不转发 | 默认只剥除 hop-by-hop 头，Cookie 等全部透传 |
| 放行 Cookie 的配置 | `zuul.sensitiveHeaders: []` | 默认即放行；需要剥离时用 `RemoveRequestHeader=Cookie` |
| 动态路由属性 | `ZuulProperties`（需自定义 Bean 并加 `@RefreshScope`） | `GatewayProperties`（自动绑定）+ `RouteRefreshListener` 自动刷新 |
| 自定义属性刷新 | `ZuulConfig` 中的 `@RefreshScope` Bean | `GatewayConfig` 中的 `@RefreshScope` `IgnoredPathProperties` Bean |
| 刷新触发方式 | 配置中心 Bus 刷新 | 配置中心 `/actuator/busrefresh`，或网关 `/actuator/refresh`、`/actuator/gateway/refresh` |

- 调用链（Cookie）：

```text
curl -H "Cookie: user=test" /myProduct/product/list
  → api-gateway NettyRoutingFilter（filterRequest：仅移除 hop-by-hop 头，Cookie 保留）
  → product ProductController.list(HttpServletRequest request)
  → request.getCookies() → 日志输出 Cookie
```

- 调用链（动态路由）：

```text
config-repo/api-gateway-dev.yml 修改
  → config Server POST /actuator/busrefresh
  → RabbitMQ springCloudBus
  → api-gateway 收到刷新事件
  → ContextRefresher.refresh()
  → EnvironmentChangeEvent（ConfigurationPropertiesRebinder 重绑 GatewayProperties、gateway.*）
  → RefreshScopeRefreshedEvent
  → RouteRefreshListener → RefreshRoutesEvent
  → CachingRouteLocator 重建路由 → 新路由生效
```

- 命令示例：

```bash
curl -H "Cookie: user=test" http://localhost:9000/myProduct/product/list
curl -X POST http://localhost:8081/actuator/busrefresh
curl http://localhost:9000/actuator/gateway/routes
```

- 限制条件：动态路由依赖配置中心（Config Server）、RabbitMQ 与 Spring Cloud Bus；`config-repo/api-gateway-dev.yml` 必须同步到配置中心远程仓库才会被拉取；网关需暴露 actuator 端点。

## 2. 主流程图

### 2.1 Cookie 透传链路

![Cookie 透传链路](pic/GatewayCookie_flow.svg)

### 2.2 动态路由刷新流程

![动态路由刷新流程](pic/GatewayDynamicRoute_refresh.svg)

## 3. 主要函数/类分析

### 主要分析项清单

| 项 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `ProductController.list`（改动部分） | 是 | 展开分析 | 新增 `HttpServletRequest` 参数、Cookie 读取与日志 |
| `GatewayConfig.ignoredPathProperties` | 是 | 展开分析 | 对应课程 `ZuulConfig`，声明刷新作用域 Bean |
| `IgnoredPathFilter.filter` | 是 | 展开（引用 8-2） | 刷新后读取新的 `gateway.ignored-patterns` |
| `config-repo/api-gateway-dev.yml` | 是 | 展开分析 | 动态路由与忽略规则的配置来源 |
| `GatewayProperties` / `RouteRefreshListener` | 是 | 框架源码说明 | 动态路由刷新机制的核心类 |
| `IgnoredPathProperties` getter/setter | 否 | 汇总表格 | 简单属性访问 |

### 3.1 ProductController.list（51-59 行改动部分）

```java
@GetMapping("/list")
public ResultVO<ProductVO> list(HttpServletRequest request) {
    // 8-3：验证 Cookie 是否经网关透传（Spring Cloud Gateway 默认转发全部请求头）
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
        for (Cookie cookie : cookies) {
            log.info("收到 Cookie：{}={}", cookie.getName(), cookie.getValue());
        }
    }
    ...
}
```

**要点**：

- **参数注入**：Spring MVC 自动注入 `HttpServletRequest`，不改动原有业务逻辑与返回结构；
- **空值保护**：请求未携带 Cookie 时 `getCookies()` 返回 `null`，需判空后再遍历；
- **验证方式**：通过 `curl -H "Cookie: user=test"` 访问网关，观察 product 日志确认 Cookie 透传成功；
- **对比课程**：课程用 `zuul.sensitiveHeaders: []` 放行 Cookie；本项目 Gateway 默认透传，无需配置。

### 3.2 GatewayConfig.ignoredPathProperties（19-28 行）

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

**要点**：

- **对应 ZuulConfig**：课程通过 `@ConfigurationProperties("zuul") + @RefreshScope` 的 `ZuulProperties` 让路由配置刷新生效；本项目路由已由框架自动刷新，这里只让自定义属性 `gateway.ignored-patterns` 参与刷新；
- **@RefreshScope**：刷新事件发生后该 Bean 在下次访问时重新创建并绑定最新配置，`IgnoredPathFilter` 持有的代理对象因此读取到新规则；
- **属性类解耦**：`IgnoredPathProperties` 去掉 `@Component`，改由配置类集中注册，与课程 `ZuulConfig` 的写法一致。

### 3.3 IgnoredPathFilter.filter（33-45 行，刷新后的读取方）

- `IgnoredPathFilter` 通过构造器注入 `IgnoredPathProperties`（`@RefreshScope` 代理），每次 `filter()` 调用 `properties.getIgnoredPatterns()` 都会取到刷新后的最新列表；
- 匹配与拒绝逻辑同 8-2 分析文档，此处不再重复；
- **要点**：刷新规则后无需重启，下一次请求立即按新规则拦截或放行。

### 3.4 配置来源（config-repo/api-gateway-dev.yml）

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

**要点**：

- **配置外置**：8-2 写在网关本地 `bootstrap.yml` 的路由与忽略规则迁移到配置中心，`bootstrap.yml` 只保留应用名、配置中心、Eureka、RabbitMQ；
- **远程同步前提**：Config Server 读取的是 Gitee 远程配置仓库 `springcloudmuke_repo`，本仓库的 `config-repo/api-gateway-dev.yml` 需提交到该配置仓库才会被下发；
- **可刷新范围**：`spring.cloud.gateway.routes` 决定路由表，`gateway.ignored-patterns` 决定忽略路径，两者都支持热刷新。

### 3.5 框架关键类（动态路由机制）

| 类 | 作用 |
|---|---|
| `GatewayProperties` | `@ConfigurationProperties("spring.cloud.gateway")`，承载 `routes`、`defaultFilters` 等配置；`ConfigurationPropertiesRebinder` 在 `EnvironmentChangeEvent` 后重新绑定 |
| `PropertiesRouteDefinitionLocator` | 从 `GatewayProperties` 读取 `RouteDefinition` 列表 |
| `RouteRefreshListener` | 监听 `RefreshScopeRefreshedEvent` / `InstanceRegisteredEvent` / 心跳事件，发布 `RefreshRoutesEvent` |
| `CachingRouteLocator` | 收到 `RefreshRoutesEvent` 后清空并重建路由缓存 |
| `ContextRefresher` | Bus 刷新事件触发 `refresh()`：更新 Environment → 发布 `EnvironmentChangeEvent` → 刷新作用域 → 发布 `RefreshScopeRefreshedEvent` |

### 辅助函数

| 函数 | 说明 |
|---|---|
| `IgnoredPathProperties.getIgnoredPatterns()` / `setIgnoredPatterns()` | 属性读写，供 `IgnoredPathFilter` 与配置绑定使用 |

**对象转换**：网关层不涉及业务 Entity/VO 转换；`RouteDefinition` → `Route` 由 `RouteDefinitionRouteLocator` 依据配置转换（断言、过滤器工厂实例化）。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 默认行为不同需注意 | Zuul 默认剥离敏感头，Gateway 默认透传；迁移时安全策略要重新评估 |
| 路由配置外置 | 路由与忽略规则放配置中心，配合 Bus 刷新实现不停机调整路由 |
| 刷新=重绑+清缓存 | `EnvironmentChangeEvent` 重绑属性，`RefreshScopeRefreshedEvent` 触发 `RefreshRoutesEvent` 清路由缓存 |
| 自定义属性也要刷新 | 非框架内置的 `gateway.ignored-patterns` 需显式 `@RefreshScope` 才会随刷新重建 |
| 刷新入口多样 | 配置中心 `/actuator/busrefresh` 广播；网关 `/actuator/refresh` 局部刷新；`/actuator/gateway/refresh` 仅清路由缓存 |

## 5. 已知问题 / 风险

- **Cookie 默认全量透传有安全风险**：下游服务会收到客户端所有 Cookie/Authorization，生产环境应按需剥离或在网关统一鉴权。
- **本地 config-repo 与远程配置仓库需手工同步**：修改 `config-repo/api-gateway-dev.yml` 后若未推送到 Gitee `springcloudmuke_repo`，配置中心下发不到，动态路由不会生效。
- **Bus 刷新影响所有实例**：`/actuator/busrefresh` 广播到所有 Bus 客户端，需谨慎在生产使用并做好权限控制。
- **actuator 全量暴露**：`management.endpoints.web.exposure.include: "*"` 仅为本地演示方便，生产应限制暴露范围。
- **刷新延迟与瞬时不一致**：Bus 基于 RabbitMQ 异步投递，各实例生效时间有先后；同步期间新旧路由可能并存。
- **`@RefreshScope` 代理注意事项**：被注入的 Bean 是 CGLIB 代理，属性对象在刷新后重建；若在构造阶段缓存其值会拿到旧配置（当前 `IgnoredPathFilter` 每次调用实时读取，无此问题）。
- **依赖 RabbitMQ**：网关新增 Bus 后强依赖 RabbitMQ 可用，否则刷新广播不可达（路由初始加载不受影响，但无动态刷新）。

## 6. 建议改进方向

1. 网关统一鉴权：在 Pre 阶段用过滤器校验 Token，默认过滤掉不需要透传的敏感头，替代各服务自行处理。
2. 将配置同步自动化：通过 CI 或脚本将本仓库 `config-repo/` 同步到配置中心远程仓库，避免手工遗漏。
3. 生产环境精细控制 actuator 暴露端点，并对 `/actuator/busrefresh`、`/actuator/gateway/routes` 做权限保护。
4. 为动态路由变更加入发布流程与回滚策略（如灰度指定 `destination` 刷新单个实例）。
5. 增加自动化集成测试：启动网关后修改配置属性并触发 `RefreshRoutesEvent`，断言路由表变化。
