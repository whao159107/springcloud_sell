# AuthFilter 权限校验（上）分析

> 所属类：`com.imooc.apigateway.filter.AuthFilter`
> 功能：在网关前置阶段按接口校验 Cookie 与 Redis 登录信息：`/order/create` 需要 openid Cookie，`/order/finish` 需要 token Cookie 且 Redis 中存在 `token_{token}`
> 对应视频：第 9 章 Zuul 综合使用 · 9-7 完成权限校验（上）
> 相关文档：[完成权限校验（上）](../docs/guide/zuul-auth-check-upper.md)

---

## 1. 概述

- 函数定位：请求进入网关后的前置鉴权过滤器（在路由转发之前）：

```text
HTTP 请求
  → IgnoredPathFilter（HIGHEST_PRECEDENCE）
  → AuthFilter（HIGHEST_PRECEDENCE + 10）
      path == /order/create：Cookie openid 非空？否 → 401
      path == /order/finish：Cookie token 非空？→ Redis GET token_{token} 非空？否 → 401
      其他 path（如 /product/list）：放行
  → StripPrefix / lb://order / lb://product → 下游服务
```

- 核心区别（课程 Zuul vs 本项目 Gateway）：

| 维度 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 过滤器 | `AuthFilter extends ZuulFilter`（PRE_TYPE） | `AuthFilter implements GlobalFilter, Ordered` |
| 读取请求 | `RequestContext.getRequest()` → `HttpServletRequest` | `ServerWebExchange.getRequest()` |
| 读取 Cookie | `CookieUtil.get(request, "openid")` 返回 `Cookie` | `CookieUtil.get(exchange, "openid")` 返回 `String` |
| 查 Redis | `StringRedisTemplate.opsForValue().get(...)` 同步 | `ReactiveStringRedisTemplate.opsForValue().get(...)` 返回 `Mono<String>` |
| 拦截 | `setSendZuulResponse(false)` + `setResponseStatusCode(401)` | `response.setStatusCode(401)` + `response.setComplete()` |
| 判断路径 | `/order/order/create`、`/order/order/finish` | `/order/create`、`/order/finish`（本项目无 context-path） |

- 命令示例：

```bash
curl -i -X POST "http://localhost:9000/order/create"                     # 401
curl -i -b cookies-buyer.txt -X POST "http://localhost:9000/order/create" # 放行
curl -i -b cookies-seller.txt -X POST "http://localhost:9000/order/finish?orderId=xxx"
```

- 限制条件：仅校验登录态是否存在（Cookie/Redis 非空），未校验 token 对应的角色；每次 `/order/finish` 请求都会查询一次 Redis；本分支尚未拆分买家/卖家过滤器（9-8 完成）。

## 2. 主流程图

### 2.1 AuthFilter 权限校验流程

![AuthFilter 权限校验流程](pic/AuthFilter_upper_flow.svg)

### 2.2 登录信息在 user 服务与网关之间的流转

![登录信息在 user 服务与网关之间的流转](pic/AuthFilter_upper_authData.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `AuthFilter.filter()` | 是 | 展开分析 | 核心鉴权逻辑，含路径判断、Cookie 判断、Redis 查询分支 |
| `AuthFilter.unauthorized()` | 否 | 汇总表格 | 设置 401 并结束响应 |
| `AuthFilter.getOrder()` | 否 | 汇总表格 | 返回顺序值 |
| `CookieUtil.get()` | 是 | 展开分析 | 从 ServerWebExchange 读 Cookie |
| `ReactiveStringRedisTemplate.opsForValue().get()` | 否 | 汇总表格 | Spring Data Redis 响应式 API |

### 3.1 AuthFilter.filter（38-64 行）

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    String uri = exchange.getRequest().getURI().getPath();

    // /order/create 只能买家访问（cookie 里有 openid）
    if ("/order/create".equals(uri)) {
        String openid = CookieUtil.get(exchange, CookieConstant.OPENID);
        if (!StringUtils.hasText(openid)) {
            return unauthorized(exchange);
        }
    }

    // /order/finish 只能卖家访问（cookie 里有 token，并且对应的 redis 中有值）
    if ("/order/finish".equals(uri)) {
        String token = CookieUtil.get(exchange, CookieConstant.TOKEN);
        if (!StringUtils.hasText(token)) {
            return unauthorized(exchange);
        }
        return redisTemplate.opsForValue()
                .get(String.format(RedisConstant.TOKEN_TEMPLATE, token))
                .defaultIfEmpty("")
                .flatMap(value -> StringUtils.hasText(value) ? chain.filter(exchange) : unauthorized(exchange));
    }

    // /product/list 都可访问，其他请求直接放行
    return chain.filter(exchange);
}
```

**要点**：

- **前置统一鉴权**：`getOrder()` 返回 `HIGHEST_PRECEDENCE + 10`（71-74 行），在路由转发之前执行；
- **`/order/create` 买家校验**：只检查 Cookie `openid` 是否存在且非空，不存在返回 401（43-48 行）；
- **`/order/finish` 卖家校验**：先检查 Cookie `token` 非空，再用 `String.format("token_%s", token)` 到 Redis 查询（50-60 行）；
- **响应式 Redis 查询**：`ReactiveStringRedisTemplate.opsForValue().get` 返回 `Mono<String>`，`defaultIfEmpty("")` 把无值转为空串，`flatMap` 中根据是否非空决定 `chain.filter(exchange)` 放行或返回 401；
- **其他路径放行**：`/product/list` 及未列出的接口直接 `chain.filter(exchange)`（62-63 行）；
- **与课程的差异**：课程使用 `HttpServletRequest` + 同步 `StringRedisTemplate`；本项目基于 WebFlux，使用 `ServerWebExchange` + `ReactiveStringRedisTemplate`，避免阻塞事件循环线程。

#### 流程图

![AuthFilter 权限校验流程](pic/AuthFilter_upper_flow.svg)

### 3.2 CookieUtil.get（14-17 行）

```java
public static String get(ServerWebExchange exchange, String name) {
    HttpCookie cookie = exchange.getRequest().getCookies().getFirst(name);
    return cookie == null ? null : cookie.getValue();
}
```

**要点**：

- **Reactive 请求读取**：`exchange.getRequest().getCookies()` 返回 `MultiValueMap<String, HttpCookie>`，`getFirst(name)` 取同名第一个 Cookie；
- **空值处理**：Cookie 不存在返回 `null`，调用方用 `StringUtils.hasText` 判断；
- **对应课程**：课程 `CookieUtil.get(HttpServletRequest, name)` 遍历 `request.getCookies()` 数组匹配名称。

### 3.3 辅助说明

| 函数/类 | 说明 |
|---|---|
| `AuthFilter.unauthorized(exchange)`（66-69 行） | 设置 `401 UNAUTHORIZED` 并 `setComplete()` 结束响应 |
| `AuthFilter.getOrder()`（71-74 行） | `Ordered.HIGHEST_PRECEDENCE + 10`，排在 IgnoredPathFilter 之后、路由前 |
| `CookieConstant` | `OPENID="openid"`、`TOKEN="token"`、`expire=7200` |
| `RedisConstant.TOKEN_TEMPLATE` | `"token_%s"`，与 user 服务写入 key 一致 |
| `ReactiveStringRedisTemplate` | Spring Boot `RedisReactiveAutoConfiguration` 自动配置的响应式 Redis 模板 |
| `StringUtils.hasText` | 判断字符串非 null 且含非空白字符 |

**对象转换**：无 Entity/VO 转换；URL 路径字符串与 Cookie 字符串直接比较，Redis 返回的 openid 仅判断非空。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 网关统一鉴权 | 所有接口的登录校验集中在 AuthFilter，业务服务专注业务 |
| 两层登录数据 | `/order/create` 用 Cookie openid（简单校验）；`/order/finish` 用 token + Redis（服务端可校验、可过期） |
| 响应式非阻塞 | WebFlux 下用 `ReactiveStringRedisTemplate` + `Mono.flatMap` 链式判断，不阻塞 Netty 线程 |
| 按路径最小校验 | 只对需要权限的接口校验，其余直接放行；商品列表开放访问 |
| 401 短路 | 校验失败立即设置 401 并结束响应，不转发下游 |

## 5. 已知问题 / 风险

- **token 未校验角色**：Redis 中 token 只映射到 openid，过滤器未进一步判断角色是否为卖家；若买家 token 也能调用 `/order/finish`（与规则不符）。
- **openid Cookie 可伪造**：`/order/create` 只检查 openid 非空，未校验来源合法性。
- **路径硬编码**：`/order/create`、`/order/finish` 硬编码在过滤器中，路径调整需改代码，且课程/本项目路径存在差异易错。
- **每请求 Redis 查询**：`/order/finish` 每次请求都访问 Redis，高并发下需连接池与超时配置；Redis 不可用时请求会失败（需降级/错误处理）。
- **401 无可读响应体**：仅返回状态码，客户端无法获知失败原因。
- **过滤器职责混杂**：单个过滤器同时负责多个接口校验，难以扩展（9-8 将拆分为 AuthBuyerFilter、AuthSellerFilter）。

## 6. 建议改进方向

1. 9-8 拆分买家/卖家过滤器并加入 `shouldFilter` 等价逻辑，按接口精确匹配。
2. 从 Redis 取到 openid 后进一步校验用户角色 / token 合法性，避免伪造与越权。
3. 将接口-角色权限规则配置化（YAML/数据库/注解），而非硬编码路径。
4. Redis 查询增加容错（超时、降级、缓存）与监控指标。
5. 统一鉴权失败响应体（JSON code/message）并记录审计日志。
