# 网关 Pre 和 Post 过滤器分析

> 所属模块：`api-gateway`
> 功能：前置过滤器校验 token（未带 token 返回 401），后置过滤器在响应中添加 `X-Foo` 响应头
> 对应视频：第 9 章 Zuul 综合使用 · 9-1 Zuul：Pre和Post过滤器
> 相关文档：[Zuul：Pre 和 Post 过滤器](../docs/guide/zuul-pre-post-filter.md)

---

## 1. 概述

- 函数定位：请求进入网关后的过滤器链：

```text
HTTP 请求
  → api-gateway（WebFlux）
  → IgnoredPathFilter（最高优先级，忽略路径直接 404）
  → TokenFilter（Pre）：无 token → 401 结束；有 token → 放行
  → 路由过滤器：StripPrefix=1 → lb://product
  → NettyRoutingFilter（转发到 product）
  → AddResponseHeaderFilter（Post）：响应头设置 X-Foo=UUID
  → 返回响应
```

- 核心区别：

| 维度 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| Pre 过滤器 | `filterType()=PRE_TYPE`，`filterOrder()=PRE_DECORATION_FILTER_ORDER-1` | `GlobalFilter`，`getOrder()` 小于路由过滤器 |
| 获取请求 | `RequestContext.getRequest()`（Servlet `HttpServletRequest`） | `ServerWebExchange.getRequest()`（Reactive） |
| 读取参数 | `request.getParameter("token")` | `exchange.getRequest().getQueryParams().getFirst("token")` |
| 拦截响应 | `setSendZuulResponse(false)` + `setResponseStatusCode(401)` | `response.setStatusCode(UNAUTHORIZED)` + `response.setComplete()` |
| Post 过滤器 | `filterType()=POST_TYPE`，`SEND_RESPONSE_FILTER_ORDER-1` | `chain.filter(exchange).then(...)` 回调中修改响应头 |

- 命令示例：

```bash
# 401
curl -i http://localhost:9000/myProduct/product/list
# 200，响应头含 X-Foo
curl -i "http://localhost:9000/myProduct/product/list?token=abc"
```

- 限制条件：TokenFilter 校验的是固定参数 `token` 是否为空，未校验合法性；会被 9-3 的鉴权过滤器替代。

## 2. 主流程图

### 2.1 网关 Pre/Post 过滤器执行流程

![网关 Pre/Post 过滤器执行流程](pic/PrePostFilter_chain.svg)

### 2.2 TokenFilter 判定流程

![TokenFilter 判定流程](pic/PrePostFilter_TokenFilter.svg)

### 2.3 整体微服务架构（网关在系统中的位置）

![整体微服务架构（网关在系统中的位置）](pic/Microservice_architecture.png)

课程 9-1 开篇的整体架构图：客户端（手机/PC）经 Nginx 负载均衡进入 Zuul（本项目对应 api-gateway），由 Zuul 路由到 Service A/B/C；
各服务与 Zuul 注册到 Eureka，从配置中心 Config（本地 Git 仓库，经 Spring Cloud Bus 广播刷新）拉取配置，服务间通过 Feign 调用，
Sleuth 将链路数据上报 Zipkin，Hystrix Dashboard 监控熔断，服务与中间件（MySQL、Redis）之间通过消息总线 RabbitMQ 通信。
本章的 Pre/Post 过滤器即位于 Zuul 这一层，在路由转发前后统一处理请求与响应。

## 3. 主要函数/类分析

### 主要分析项清单

| 项 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `TokenFilter.filter` | 是 | 展开分析 | 含判断分支与 401 响应处理 |
| `AddResponseHeaderFilter.filter` | 是 | 展开分析 | 含响应回调与顺序控制 |
| `IgnoredPathFilter` / 路由过滤器 | 否 | 汇总表格 | 8-2/8-3 已有，本节仅作为链路上下文 |

### 3.1 TokenFilter.filter（22-31 行）

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    String token = exchange.getRequest().getQueryParams().getFirst("token");
    if (!StringUtils.hasText(token)) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }
    return chain.filter(exchange);
}

@Override
public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 10; }
```

**要点**：

- **前置执行**：`getOrder()` 使用 `HIGHEST_PRECEDENCE + 10`，在 `IgnoredPathFilter`（`HIGHEST_PRECEDENCE`）之后、路由过滤器之前执行；
- **拦截方式**：token 为空时设置 `401 UNAUTHORIZED` 并直接 `setComplete()`，不调用 `chain.filter(exchange)`，请求不会转发到下游；
- **放行方式**：token 非空时调用 `chain.filter(exchange)` 继续后续过滤器链；
- **与课程差异**：课程用 `TokenFilter extends ZuulFilter` 的 `PRE_TYPE`；Gateway 无类型概念，通过位置（调用 `chain.filter` 之前）与 order 模拟 Pre。

#### 流程图

![TokenFilter 判定流程](pic/PrePostFilter_TokenFilter.svg)

### 3.2 AddResponseHeaderFilter.filter（23-27 行）

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    return chain.filter(exchange).then(Mono.fromRunnable(() ->
            exchange.getResponse().getHeaders().set(HEADER_NAME, UUID.randomUUID().toString())));
}

@Override
public int getOrder() { return Ordered.LOWEST_PRECEDENCE - 1; }
```

**要点**：

- **后置语义**：通过 `chain.filter(exchange).then(...)` 把写响应头的动作放到下游响应返回之后执行，对应课程 `POST_TYPE`；
- **顺序选择**：order 为 `LOWEST_PRECEDENCE - 1`，位于 `NettyRoutingFilter`（`LOWEST_PRECEDENCE`）之前的内层，确保响应头在 `NettyWriteResponseFilter`（order `-1`）写出响应前设置完成；
- **随机值**：`UUID.randomUUID()` 生成 `X-Foo` 值，便于在浏览器/curl 中确认响应经过了后置过滤器。

### 辅助说明

| 顺序 / 常量 | 说明 |
|---|---|
| `IgnoredPathFilter` order = `HIGHEST_PRECEDENCE` | 8-2 加入的路径排除过滤器，最先执行 |
| `TokenFilter` order = `HIGHEST_PRECEDENCE + 10` | 紧随其后校验 token |
| `StripPrefix=1` | 路由级过滤器，绕过 `/myProduct` 前缀 |
| `NettyRoutingFilter` order = `LOWEST_PRECEDENCE` | 转发请求，并回填下游响应头/状态码 |
| `NettyWriteResponseFilter` order = `-1` | 包裹整条链，链完成后写出响应 |
| `AddResponseHeaderFilter` order = `LOWEST_PRECEDENCE - 1` | 紧接路由转发完成之后设置响应头 |

**对象转换**：无业务对象转换，过滤器只读写请求/响应头与状态码。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 过滤器类型按阶段划分 | Zuul Pre/Route/Post/Error；Gateway 用 order 与 `chain.filter` 前后位置表达 |
| 拦截即短路 | 前置校验不通过时直接写状态码并 `setComplete()`，不继续链 |
| 后置用 then 回调 | `chain.filter(exchange).then(...)` 在响应返回后执行 |
| 顺序决定结果 | 后置响应头的 order 必须早于响应写出过滤器，否则可能不生效 |
| 通用校验先做 | TokenFilter 对全部请求生效，后续 9-3 替换为按接口区分角色的鉴权过滤器 |

## 5. 已知问题 / 风险

- **Token 仅判空**：`TokenFilter` 只检查参数是否存在，任何非空 token 都能通过，不具备真实鉴权能力（9-3~9-8 逐步完善）。
- **token 放在 URL 参数**：实际项目中不应把凭证放在查询参数，易被日志/浏览器历史记录泄露，后续改为 Cookie 等方案。
- **对所有请求生效**：包括登录接口、静态资源等也会被拦截，需要按路径放行（9-3 的 `shouldFilter` 思路）。
- **响应头顺序敏感**：若 order 设置不当（在响应写出之后设置），`X-Foo` 不会出现在客户端响应中。
- **后置回调异常处理**：`Mono.fromRunnable` 内异常不会被业务处理，可能影响响应写出，需保持回调逻辑轻量。

## 6. 建议改进方向

1. TokenFilter 改为校验 token 合法性（JWT 验签或查询 Redis），而非仅判空。
2. 按接口路径控制是否需要鉴权（用 `shouldFilter` 等价逻辑：在 filter 中先判断路径再校验）。
3. 凭证改从 Header/Cookie 读取，避免 URL 暴露。
4. 后置过滤器用于统计耗时、记录访问日志时，使用异步无阻塞逻辑并做好异常兜底。
5. 通过 9-3 ~ 9-8 的 AuthFilter 逐步替换本节的演示过滤器，最终按买家/卖家接口分别鉴权。
