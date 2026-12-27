# Zuul：Pre 和 Post 过滤器

> 分支：`zuul_9.1`
> 对应课程：第 9 章 Zuul 综合使用 · 9-1 Zuul：Pre和Post过滤器
> 相关文档：[Pre 和 Post 过滤器分析](../doc/PrePostFilter分析.md) | [Zuul：路由和高可用小结](zuul-ha-summary.md)

## 1. 本节目标

通过两个自定义过滤器理解 Zuul 的过滤器类型与执行顺序：

| 过滤器 | 类型 | 作用 |
|---|---|---|
| `TokenFilter` | 前置（Pre） | 校验请求参数 `token`，为空直接返回 401，不转发下游 |
| `AddResponseHeaderFilter` | 后置（Post） | 响应返回前增加 `X-Foo` 响应头（随机 UUID） |

## 2. 课程中的 Zuul 写法

Zuul 过滤器继承 `ZuulFilter`，通过 `filterType()` 指定类型、`filterOrder()` 指定顺序：

```java
@Component
public class TokenFilter extends ZuulFilter {
    @Override public String filterType() { return PRE_TYPE; }
    @Override public int filterOrder() { return PRE_DECORATION_FILTER_ORDER - 1; }
    @Override public boolean shouldFilter() { return true; }
    @Override public Object run() {
        RequestContext requestContext = RequestContext.getCurrentContext();
        HttpServletRequest request = requestContext.getRequest();
        String token = request.getParameter("token");
        if (StringUtils.isEmpty(token)) {
            requestContext.setSendZuulResponse(false);
            requestContext.setResponseStatusCode(HttpStatus.UNAUTHORIZED.value());
        }
        return null;
    }
}
```

```java
@Component
public class addResponseHeaderFilter extends ZuulFilter {
    @Override public String filterType() { return POST_TYPE; }
    @Override public int filterOrder() { return SEND_RESPONSE_FILTER_ORDER - 1; }
    @Override public boolean shouldFilter() { return true; }
    @Override public Object run() {
        RequestContext requestContext = RequestContext.getCurrentContext();
        HttpServletResponse response = requestContext.getResponse();
        response.setHeader("X-Foo", UUID.randomUUID().toString());
        return null;
    }
}
```

Zuul 常用过滤器顺序常量：`DEBUG_FILTER_ORDER=1`、`FORM_BODY_WRAPPER_FILTER_ORDER=-1`、`PRE_DECORATION_FILTER_ORDER=5`、`RIBBON_ROUTING_FILTER_ORDER=10`、`SEND_ERROR_FILTER_ORDER=0`、`SEND_FORWARD_FILTER_ORDER=500`、`SEND_RESPONSE_FILTER_ORDER=1000`。

## 3. 本项目适配（Spring Cloud Gateway）

Spring Cloud Gateway 的过滤器分为 `GatewayFilter`（路由级）与 `GlobalFilter`（全局），没有 Pre/Post 类型之分，通过 `Ordered` 控制先后：

- **Pre 阶段**：过滤器在 `chain.filter(exchange)` 之前执行，可拦截并结束响应；
- **Post 阶段**：`chain.filter(exchange).then(...)` 在下游响应返回后执行。

`TokenFilter`：

```java
@Component
public class TokenFilter implements GlobalFilter, Ordered {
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
}
```

`AddResponseHeaderFilter`：

```java
@Component
public class AddResponseHeaderFilter implements GlobalFilter, Ordered {
    private static final String HEADER_NAME = "X-Foo";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return chain.filter(exchange).then(Mono.fromRunnable(() ->
                exchange.getResponse().getHeaders().set(HEADER_NAME, UUID.randomUUID().toString())));
    }

    @Override
    public int getOrder() { return Ordered.LOWEST_PRECEDENCE - 1; }
}
```

## 4. 启动与测试

前置：Eureka、Config、product、api-gateway（9000）已启动。

```bash
# 1. 不带 token：TokenFilter 拦截，返回 401
curl -i http://localhost:9000/myProduct/product/list

# 2. 带 token：转发成功，且响应头包含 X-Foo
curl -i "http://localhost:9000/myProduct/product/list?token=abc"
```

## 5. Zuul 与 Gateway 过滤器对照

| 能力 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 过滤器基类 | `ZuulFilter`（`ZuulFilter` 继承） | `GlobalFilter` / `GatewayFilter` |
| 类型 | `filterType()`：pre / route / post / error | 无类型，用 `getOrder()` 和调用 `chain.filter` 的位置区分 |
| 顺序 | `filterOrder()` | `getOrder()`（越小越先执行） |
| Pre 拦截 | `setSendZuulResponse(false)` + 状态码 | 设置响应状态码并 `return response.setComplete()` |
| Post 处理 | `POST_TYPE` + `RequestContext` 中的 response | `chain.filter(exchange).then(...)` 修改响应头 |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `api-gateway/src/main/java/com/imooc/apigateway/filter/TokenFilter.java` | 前置过滤器：校验 token |
| `api-gateway/src/main/java/com/imooc/apigateway/filter/AddResponseHeaderFilter.java` | 后置过滤器：增加 `X-Foo` 响应头 |
