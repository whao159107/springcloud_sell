# 网关路由转发分析

> 所属模块：`api-gateway`
> 功能：按路径断言把请求转发到 `product` 服务，并通过全局过滤器排除内部接口
> 对应视频：第 8 章 服务网关 · 8-2 Zuul：路由转发，排除和自定义
> 相关文档：[Zuul：路由转发、排除和自定义](../docs/guide/zuul-routing-exclude-custom.md)

---

## 1. 概述

- 函数定位：从 HTTP 入口进入网关，经全局过滤器校验后按路由定义转发到下游服务：

```text
HTTP 请求
  → api-gateway:9000（Reactive Web 容器）
  → RoutePredicateHandlerMapping（匹配 Path 断言，选出 Route）
  → GlobalFilter：IgnoredPathFilter（命中忽略规则直接 404）
  → GatewayFilterChain：StripPrefix=1（去除第一段路径）
  → ReactiveLoadBalancerClientFilter（lb://product → Eureka 中 product 实例）
  → NettyRoutingFilter（转发 HTTP 请求）
  → product ProductController（/product/list、/product/decreaseStock）
  → 响应原路返回客户端
```

- 核心区别（课程 Zuul vs 本项目 Spring Cloud Gateway）：

| 维度 | Zuul（课程） | Spring Cloud Gateway（本项目） |
|---|---|---|
| 引入方式 | `@EnableZuulProxy` | 引入 `spring-cloud-starter-gateway`，自动配置 |
| 运行模型 | Servlet 阻塞（Zuul 1.x） | WebFlux 响应式 + Netty |
| 路由配置 | `zuul.routes.<name>.path` + `serviceId` | `spring.cloud.gateway.routes[]`：`predicates: Path=...` + `uri: lb://...` |
| 路径去前缀 | 默认剥离匹配前缀 | 显式 `StripPrefix=1` |
| 排除路径 | `zuul.ignored-patterns` 内置 | 自定义 `IgnoredPathFilter` + `gateway.ignored-patterns` |
| 自动路由 | 按 `serviceId` 自动生成 `/<serviceId>/**` | 需显式配置（或开启 discovery locator） |

- 命令示例：

```bash
# 正常路由
curl http://localhost:9000/myProduct/product/list
# 被排除的接口（返回 404）
curl -X POST http://localhost:9000/myProduct/product/listForOrder \
  -H "Content-Type: application/json" -d '["157875196366160022"]'
```

- 限制条件：需要先启动 Eureka、Config 与 product 服务；路由配置在本地 `bootstrap.yml` 中，修改后需重启网关（动态路由见 8-3）。

## 2. 主流程图

### 2.1 网关请求路由与过滤总流程

![网关请求路由与过滤总流程](pic/GatewayRoute_flow.svg)

### 2.2 IgnoredPathFilter 判定流程

![IgnoredPathFilter 判定流程](pic/GatewayRoute_IgnoredPathFilter.svg)

## 3. 主要函数/类分析

### 主要分析项清单

| 项 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `ApiGatewayApplication.main` | 是 | 展开分析 | 启动入口，装配 Gateway 自动配置 |
| `IgnoredPathProperties` | 是 | 展开分析 | 绑定 `gateway.ignored-patterns` |
| `IgnoredPathFilter.filter` | 是 | 展开分析 | 含循环、分支与 404 响应处理 |
| `bootstrap.yml` 路由配置 | 是 | 展开分析 | 路由转发核心配置 |
| 下游 `ProductController.list` / `listForOrder` / `decreaseStock` | 否 | 汇总表格 | 非本节新增，仅作为转发目标说明 |

### 3.1 ApiGatewayApplication（1-19 行）

```java
@SpringBootApplication
public class ApiGatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
```

**要点**：

- **无需代理注解**：课程使用 `@EnableZuulProxy` 开启 Zuul；Gateway 只需引入 `spring-cloud-starter-gateway`，`GatewayAutoConfiguration` 自动装配路由定位器、过滤器链与 Netty 路由过滤器。
- **响应式容器**：模块未引入 `spring-boot-starter-web`，应用以 Netty 启动，端口由 `application.yml` 的 `server.port: 9000` 指定。
- **自动注册**：依赖 `spring-cloud-starter-netflix-eureka-client`，启动后以 `api-gateway` 注册到 Eureka（见 `bootstrap.yml`）。

### 3.2 IgnoredPathProperties（1-31 行）

```java
@Component
@ConfigurationProperties(prefix = "gateway")
public class IgnoredPathProperties {
    private List<String> ignoredPatterns = new ArrayList<>();
    // getter / setter
}
```

**要点**：

- **配置绑定**：将 `gateway.ignored-patterns`（YAML 列表）绑定为 `List<String>`；
- **对应 Zuul**：等价于课程中的 `zuul.ignored-patterns`，Gateway 本身未提供该配置项，因此自定义属性 + 过滤器补足；
- **可刷新性**：`@ConfigurationProperties` Bean 在配置刷新时会被重新绑定（8-3 将其改为 `@RefreshScope` Bean 进一步演示）。

### 3.3 IgnoredPathFilter.filter（33-45 行）

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    String path = exchange.getRequest().getURI().getPath();
    for (String pattern : properties.getIgnoredPatterns()) {
        PathPattern pathPattern = pathPatternParser.parse(pattern);
        if (pathPattern.matches(PathContainer.parsePath(path))) {
            log.warn("请求路径【{}】命中忽略规则【{}】，网关拒绝转发", path, pattern);
            exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
            return exchange.getResponse().setComplete();
        }
    }
    return chain.filter(exchange);
}

@Override
public int getOrder() { return Ordered.HIGHEST_PRECEDENCE; }
```

**要点**：

- **全局过滤器**：实现 `GlobalFilter`，对所有路由生效；`Ordered.HIGHEST_PRECEDENCE` 保证在路由转发前尽早拦截；
- **模式匹配**：使用 Spring 的 `PathPatternParser` 解析 Ant 风格模式（如 `/myProduct/product/listForOrder`），对请求路径逐条匹配；
- **拒绝方式**：命中后设置响应状态码 `404` 并 `setComplete()` 结束响应，不会进入 `StripPrefix` / `LoadBalancer` / `NettyRouting` 等后续过滤器，也不会请求下游服务；
- **放行方式**：未命中任何规则时调用 `chain.filter(exchange)` 继续过滤器链。

#### 流程图

![IgnoredPathFilter 判定流程](pic/GatewayRoute_IgnoredPathFilter.svg)

### 3.4 路由配置（bootstrap.yml 11-28 行）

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

- **Path 断言**：`/myProduct/**` 匹配所有以 `/myProduct/` 开头的请求；优先级按路由定义顺序/断言匹配决定；
- **StripPrefix=1**：去掉第一段路径，`/myProduct/product/list` → `/product/list`，对接 product 服务的 `@RequestMapping("/product")` + `@GetMapping("/list")`；
- **lb://product**：使用 `ReactiveLoadBalancerClientFilter` 从 Eureka 获取 `product` 实例并负载均衡转发；
- **两条路由**：`myProduct` 是课程的自定义路由；`product` 等价于 Zuul 按 `serviceId` 自动生成的路由（Gateway 需显式声明）；
- **忽略规则两条**：分别覆盖 `/myProduct/product/listForOrder`（自定义路由入口）与 `/product/product/listForOrder`（按服务名入口），即课程中配的两条 `ignored-patterns`。

### 3.5 下游接口（汇总）

| 接口 | 方法 | 网关路径 | 说明 |
|---|---|---|---|
| `ProductController.list` | GET | `/myProduct/product/list`、`/product/product/list` | 商品列表，经网关正常转发 |
| `ProductController.decreaseStock` | POST | `/myProduct/product/decreaseStock` | 扣库存，经网关正常转发 |
| `ProductController.listForOrder` | POST | `/myProduct/product/listForOrder`、`/product/product/listForOrder` | 供 order 服务 Feign 调用的内部接口，被忽略规则拦截返回 404 |

**对象转换**：网关不解析/转换业务对象，请求体与响应体原样透传，不涉及 Entity/VO/DTO 转换。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 控制面与数据面分离 | 路由规则（配置）描述转发策略；过滤器链负责实际转发与拦截 |
| 断言决定“去哪” | `Path` 断言命中哪条 route，就转发到该 route 的 `uri` |
| 过滤器决定“怎么转” | `StripPrefix` 去前缀、`lb://` 负载均衡、`NettyRoutingFilter` 发请求 |
| 排除逻辑前置 | `IgnoredPathFilter` 以最高优先级执行，避免无效转发与下游暴露 |
| 版本适配差异明确 | Gateway 的 Route/Predicate/Filter 与 Zuul 路由/过滤器模型一一对应，但配置语法不同 |

## 5. 已知问题 / 风险

- **路径排除是粗粒度保护**：仅按 URL 拦截，`listForOrder` 作为内部接口更应配合内网隔离或鉴权；且新增入口路径时需要同步维护 `ignored-patterns` 列表。
- **路由表静态**：8-2 路由写在本地 `bootstrap.yml`，变更需重启网关，生产环境应放配置中心（8-3 解决）。
- **前缀约定易错**：`StripPrefix=1` 与下游 `@RequestMapping("/product")` 强耦合，若下游路径调整需同步修改网关过滤器和排除规则。
- **Web 栈冲突**：Gateway 基于 WebFlux，若误引入 `spring-boot-starter-web` 会启动失败。
- **循环匹配性能**：每次请求都会解析并匹配忽略规则，规则很多时可预编译 `PathPattern` 缓存（当前规则数量少，影响可忽略）。
- **`PathPatternParser` 与 Ant 通配符差异**：`PathPatternParser` 支持 `**`、`*`、`{var}`，与 Zuul 使用的 AntPathMatcher 在极端模式上存在细微差异。

## 6. 建议改进方向

1. 将忽略规则预编译为 `PathPattern` 列表并缓存，避免每次请求重复解析。
2. 将路由与忽略规则迁移到配置中心，并接入刷新机制（见 8-3）。
3. 网关层增加统一鉴权（Pre 阶段过滤器）和限流，替代单纯依靠路径排除。
4. 通过 `management.endpoints.web.exposure` 仅暴露必要 actuator 端点，生产环境不要 `include: "*"`。
5. 为网关补充路由生效的集成测试/健康检查（如 `/actuator/gateway/routes` 对比预期路由）。
