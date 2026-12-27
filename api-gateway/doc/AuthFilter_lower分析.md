# AuthFilter 权限校验（下）分析

> 所属类：`com.imooc.apigateway.filter.AuthBuyerFilter`、`com.imooc.apigateway.filter.AuthSellerFilter`
> 功能：把权限校验按接口拆分为买家/卖家两个过滤器，并使用类似于 `shouldFilter` 的路径判断只对目标接口鉴权
> 对应视频：第 9 章 Zuul 综合使用 · 9-8 完成权限校验（下）
> 相关文档：[完成权限校验（下）](../docs/guide/zuul-auth-check-lower.md)

---

## 1. 概述

- 函数定位：请求进入网关后，由两个职责单一的过滤器分别处理买家与卖家接口：

```text
HTTP 请求
  → IgnoredPathFilter（HIGHEST_PRECEDENCE）
  → AuthBuyerFilter（HIGHEST_PRECEDENCE + 10）
      path != /order/create → chain.filter 放行
      path == /order/create → 校验 Cookie openid 非空，否则 401
  → AuthSellerFilter（HIGHEST_PRECEDENCE + 11）
      path != /order/finish → chain.filter 放行
      path == /order/finish → 校验 Cookie token 非空 → Redis GET token_{token} 非空，否则 401
  → RateLimitFilter（HIGHEST_PRECEDENCE + 20，9-2 已有）→ 路由转发
```

- 核心区别（9-7 集中式 vs 9-8 拆分式）：

| 维度 | 9-7 `AuthFilter` | 9-8 `AuthBuyerFilter` + `AuthSellerFilter` |
|---|---|---|
| 职责 | 一个过滤器处理所有接口规则 | 每个过滤器只负责一个接口/角色 |
| 过滤方式 | if 判断路径后逐个校验 | 开头路径不匹配直接放行（类似 `shouldFilter()`） |
| 扩展性 | 新增接口需修改集中过滤器 | 新增接口可新增过滤器，互不影响 |
| 失败响应 | 401 `setComplete()` | 同左 |

- 命令示例：

```bash
curl -i -X POST "http://localhost:9000/order/create"                          # AuthBuyerFilter 拦截 → 401
curl -i -b cookies-buyer.txt -X POST "http://localhost:9000/order/create"     # 通过
curl -i -b cookies-seller.txt -X POST "http://localhost:9000/order/finish?orderId=xxx"  # 通过
```

- 限制条件：仅校验凭证是否存在，不校验 token 对应 openid 的角色；两个过滤器都只匹配固定路径，路径变更需改代码。

## 2. 主流程图

### 2.1 买家/卖家过滤器拆分后的鉴权流程

![买家/卖家过滤器拆分后的鉴权流程](pic/AuthFilter_lower_flow.svg)

### 2.2 分布式 Session 与 OAuth2 对比

![分布式 Session 与 OAuth2 对比](pic/AuthFilter_lower_sessionVsOAuth.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `AuthBuyerFilter.filter()` | 是 | 展开分析 | 路径判断 + Cookie 判空 + 401 分支 |
| `AuthSellerFilter.filter()` | 是 | 展开分析 | 路径判断 + Cookie 判空 + Redis 响应式查询 + 401 分支 |
| `AuthBuyerFilter.unauthorized()` / `AuthSellerFilter.unauthorized()` | 否 | 汇总表格 | 设置 401 并结束响应 |
| `getOrder()` | 否 | 汇总表格 | 返回顺序值 |

### 3.1 AuthBuyerFilter.filter（24-36 行）

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    // 等价于 Zuul 的 shouldFilter()：仅 /order/create 需要买家校验
    if (!ORDER_CREATE_URI.equals(exchange.getRequest().getURI().getPath())) {
        return chain.filter(exchange);
    }

    String openid = CookieUtil.get(exchange, CookieConstant.OPENID);
    if (!StringUtils.hasText(openid)) {
        return unauthorized(exchange);
    }
    return chain.filter(exchange);
}
```

**要点**：

- **shouldFilter 等价**：先比较请求路径是否为 `/order/create`，不是则直接放行，过滤逻辑只对下单接口生效；
- **校验规则**：`CookieUtil.get(exchange, "openid")` 读取 Cookie，`StringUtils.hasText` 判空，空则 401；
- **顺序**：`getOrder()` 返回 `HIGHEST_PRECEDENCE + 10`（43-46 行），在 IgnoredPathFilter 之后、卖家过滤器与限流过滤器之前。

#### 流程图

![买家/卖家过滤器拆分后的鉴权流程](pic/AuthFilter_lower_flow.svg)

### 3.2 AuthSellerFilter.filter（33-48 行）

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    // 等价于 Zuul 的 shouldFilter()：仅 /order/finish 需要卖家校验
    if (!ORDER_FINISH_URI.equals(exchange.getRequest().getURI().getPath())) {
        return chain.filter(exchange);
    }

    String token = CookieUtil.get(exchange, CookieConstant.TOKEN);
    if (!StringUtils.hasText(token)) {
        return unauthorized(exchange);
    }
    return redisTemplate.opsForValue()
            .get(String.format(RedisConstant.TOKEN_TEMPLATE, token))
            .defaultIfEmpty("")
            .flatMap(value -> StringUtils.hasText(value) ? chain.filter(exchange) : unauthorized(exchange));
}
```

**要点**：

- **路径判断**：只处理 `/order/finish`，其他接口直接 `chain.filter` 放行；
- **两层校验**：Cookie `token` 非空 → Redis `token_{token}` 值非空（openid）；
- **响应式链路**：`get(...)` 返回 `Mono<String>`，`defaultIfEmpty("")` 处理后空值，`flatMap` 内按结果放行或 401；
- **顺序**：`getOrder()` 返回 `HIGHEST_PRECEDENCE + 11`（55-58 行），在 AuthBuyerFilter 之后。

### 辅助函数

| 函数 | 说明 |
|---|---|
| `AuthBuyerFilter.unauthorized()` | 设置 401 `UNAUTHORIZED` 并 `setComplete()` |
| `AuthSellerFilter.unauthorized()` | 同上 |
| `CookieUtil.get(exchange, name)` | 从 `ServerWebExchange` 读取 Cookie 值，不存在返回 null |
| `ReactiveStringRedisTemplate.opsForValue().get(key)` | 响应式 Redis GET，返回 `Mono<String>` |

**对象转换**：无对象转换；过滤器只处理路径字符串、Cookie 值、Redis 值。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 单一职责 | 买家、卖家过滤逻辑分开，便于维护与扩展 |
| 路径匹配替代 shouldFilter | Gateway 无 `shouldFilter`，用过滤器内路径判断实现同等效果 |
| 责任链短路 | 鉴权失败直接设置 401 并 `setComplete()`，后续过滤器不执行 |
| 登录态数据来源分工 | openid Cookie 用于买家；token + Redis 用于卖家（覆盖失败/过期可控） |
| 标准鉴权方案的取舍 | 分布式 Session 直观但扩展性受限；OAuth2/Token 更标准，适合多端场景 |

## 5. 已知问题 / 风险

- **AuthBuyerFilter 只看 openid Cookie 非空**：伪造任意 openid 即可下单；未校验 Redis/token 与用户角色。
- **AuthSellerFilter 不区分角色**：只要 Redis 中 token 存在就放行，买家 token 也能调用 `/order/finish`。
- **路径硬编码**：`/order/create`、`/order/finish` 写死在类常量中；网关若配置前缀/版本化路径会失效。
- **Redis 故障影响可用性**：Redis 不可用时 `Mono` 报错，未做降级与友好错误响应。
- **与限流过滤器的顺序**：RateLimitFilter 在鉴权之后（+20），未登录请求也会消耗令牌桶配额；是否应先限流再鉴权需权衡。
- **无审计与日志**：鉴权失败没有日志记录，不利于安全审计；401 无响应体。

## 6. 建议改进方向

1. 鉴权失败统一返回 JSON 错误结构并记录审计日志（用户、路径、时间、原因）。
2. 从 Redis 解析 openid 后再结合用户角色/白名单做细粒度授权；角色判断应统一由网关完成。
3. 权限规则配置化（接口路径 → 角色/过滤器），避免硬编码。
4. 评估限流与鉴权顺序：高并发下先限流可保护鉴权自身的 Redis 访问。
5. 生产环境迁移到 OAuth2/JWT + Spring Cloud Gateway 的鉴权过滤器或 Spring Security 体系。
