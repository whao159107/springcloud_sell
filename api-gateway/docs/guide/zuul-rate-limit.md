# Zuul：限流

> 分支：`zuul_9.2`
> 对应课程：第 9 章 Zuul 综合使用 · 9-2 Zuul：限流
> 相关文档：[网关限流分析](../doc/RateLimit分析.md) | [Zuul：Pre 和 Post 过滤器](zuul-pre-post-filter.md)

## 1. 限流时机与算法

- **限流时机**：请求被转发到后端服务之前，在网关的前置过滤器（Pre）中执行，保护下游服务；
- **常用算法**：计数器（固定窗口）、滑动窗口、漏桶、令牌桶；
- **本节实现**：使用 Guava `RateLimiter` 的**令牌桶算法**（`RateLimiter.create(100)` 表示每秒生成 100 个令牌，每个请求消耗 1 个令牌，取不到令牌即限流）。

## 2. 课程中的 Zuul 写法

`api-gateway/pom.xml` 增加 Guava 依赖：

```xml
<dependency>
    <groupId>com.google.guava</groupId>
    <artifactId>guava</artifactId>
    <version>25.0-jre</version>
</dependency>
```

`RateLimitFilter`（课程中类名先为 `RateFilter`，后改为 `RateLimitFilter`）：

```java
@Component
public class RateLimitFilter extends ZuulFilter {
    private static final RateLimiter RATE_LIMITER = RateLimiter.create(100);

    @Override public String filterType() { return PRE_TYPE; }
    @Override public int filterOrder() { return SERVLET_DETECTION_FILTER_ORDER - 1; }
    @Override public boolean shouldFilter() { return true; }

    @Override public Object run() {
        if (!RATE_LIMITER.tryAcquire()) {
            throw new RateLimitException();
        }
        return null;
    }
}
```

`RateLimitException` 放在 `com.imooc.apigateway.exception` 包，继承 `RuntimeException`。

## 3. 本项目适配（Spring Cloud Gateway）

- Guava 版本使用 `30.1.1-jre`（API 与课程一致，适配 JDK 8 与当前项目依赖环境）；
- 用 `GlobalFilter` 实现前置限流：

```java
@Component
public class RateLimitFilter implements GlobalFilter, Ordered {
    private static final RateLimiter RATE_LIMITER = RateLimiter.create(100);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!RATE_LIMITER.tryAcquire()) {
            throw new RateLimitException();
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 20; }
}
```

`getOrder()` 位于 TokenFilter（`HIGHEST_PRECEDENCE + 10`）之后、路由过滤器之前，对应课程在 `PRE_DECORATION_FILTER_ORDER - 1` 的 Pre 阶段执行。

## 4. 测试

前置：Eureka、Config、product、api-gateway 已启动，且请求带 `token` 参数（通过 9-1 的 TokenFilter）。

```bash
# 快速发起大量请求，前 100 个/秒正常返回，超出后返回 500（抛出 RateLimitException）
for i in $(seq 1 200); do
  curl -s -o /dev/null -w "%{http_code}\n" "http://localhost:9000/myProduct/product/list?token=abc"
done | sort | uniq -c
```

观察结果：部分请求返回 `200`，超限请求返回 `500`（`RateLimitException` 未被捕获时的默认表现）。

## 5. Zuul 与 Gateway 对照

| 维度 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 依赖 | Guava RateLimiter | Guava RateLimiter（30.1.1-jre） |
| 过滤器 | `ZuulFilter`，`PRE_TYPE`，`SERVLET_DETECTION_FILTER_ORDER - 1` | `GlobalFilter`，`getOrder() = HIGHEST_PRECEDENCE + 20` |
| 限流逻辑 | `if (!RATE_LIMITER.tryAcquire()) throw new RateLimitException();` | 同左 |
| 超限表现 | 抛出异常（默认 500） | 抛出异常（WebFlux 默认 500） |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `api-gateway/pom.xml` | 增加 Guava 依赖 |
| `api-gateway/src/main/java/com/imooc/apigateway/filter/RateLimitFilter.java` | 令牌桶限流全局过滤器 |
| `api-gateway/src/main/java/com/imooc/apigateway/exception/RateLimitException.java` | 限流异常 |
