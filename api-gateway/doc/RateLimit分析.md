# 网关限流分析

> 所属模块：`api-gateway`
> 功能：在请求转发之前基于 Guava `RateLimiter` 令牌桶进行单机限流，超限抛出 `RateLimitException`
> 对应视频：第 9 章 Zuul 综合使用 · 9-2 Zuul：限流
> 相关文档：[Zuul：限流](../docs/guide/zuul-rate-limit.md)

---

## 1. 概述

- 函数定位：网关前置过滤器链中对请求进行速率控制：

```text
HTTP 请求
  → IgnoredPathFilter（HIGHEST_PRECEDENCE）
  → TokenFilter（HIGHEST_PRECEDENCE + 10，校验 token）
  → RateLimitFilter（HIGHEST_PRECEDENCE + 20）
        ├─ RATE_LIMITER.tryAcquire() == true  → chain.filter 继续转发
        └─ tryAcquire() == false → throw RateLimitException → 500 响应
  → StripPrefix / lb://product → product 服务
```

- 核心区别：

| 维度 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 过滤器基类 | `ZuulFilter` | `GlobalFilter` + `Ordered` |
| 过滤器类型 | `PRE_TYPE` | 调用 `chain.filter` 前执行即 Pre 语义 |
| 顺序 | `SERVLET_DETECTION_FILTER_ORDER - 1` | `Ordered.HIGHEST_PRECEDENCE + 20` |
| 限流算法 | Guava `RateLimiter` 令牌桶 | 同左 |
| 超限处理 | `throw new RateLimitException()` | 同左（WebFlux 默认 500） |

- 命令示例：

```bash
for i in $(seq 1 200); do
  curl -s -o /dev/null -w "%{http_code}\n" "http://localhost:9000/myProduct/product/list?token=abc"
done | sort | uniq -c
```

- 限制条件：单机内存令牌桶，多网关实例部署时阈值实际上是“实例数 × 100/秒”；`RateLimitException` 未做统一异常处理，客户端看到 500 而不是 429。

## 2. 主流程图

### 2.1 限流过滤器在网关链中的位置

![限流过滤器在网关链中的位置](pic/RateLimit_flow.svg)

### 2.2 令牌桶算法示意

![令牌桶算法示意](pic/RateLimit_tokenBucket.svg)

## 3. 主要函数/类分析

### 主要分析项清单

| 项 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `RateLimitFilter.filter` | 是 | 展开分析 | 核心限流逻辑，含分支与异常抛出 |
| `RateLimitFilter.getOrder` | 否 | 辅助表格 | 一行返回顺序值 |
| `RateLimitException` | 是 | 展开简述 | 限流失败信号，需后续统一处理 |
| `TokenFilter.filter` | 否 | 汇总表格 | 9-1 已有，作为前置链路说明 |

### 3.1 RateLimitFilter.filter（27-33 行）

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    if (!RATE_LIMITER.tryAcquire()) {
        throw new RateLimitException();
    }
    return chain.filter(exchange);
}
```

**要点**：

- **令牌桶初始化**：`private static final RateLimiter RATE_LIMITER = RateLimiter.create(100);`（25 行），全 JVM 静态共享，每秒补充 100 个令牌；
- **非阻塞获取**：`tryAcquire()` 立即尝试取 1 个令牌，返回 `false` 表示当前桶内无可用令牌（不等待），直接限流；
- **限流方式**：抛出 `RateLimitException`（运行时异常），WebFlux 默认异常处理返回 500；
- **放行方式**：获取令牌成功后调用 `chain.filter(exchange)`，进入后续 `StripPrefix`、LoadBalancer、NettyRouting 过滤器；
- **执行顺序**：`getOrder()` 返回 `HIGHEST_PRECEDENCE + 20`，在 TokenFilter 之后、路由转发之前执行，对应课程 Pre 阶段限流。

#### 流程图

![限流过滤器在网关链中的位置](pic/RateLimit_flow.svg)

### 3.2 RateLimitException（1-11 行）

```java
public class RateLimitException extends RuntimeException {
    public RateLimitException() {
        super("请求过于频繁，已被限流");
    }
}
```

**要点**：

- **异常信号**：限流失败时抛出运行时异常，打断过滤器链并终止本次请求；
- **待完善**：当前无全局异常处理器，客户端收到 500；生产应返回 `429 Too Many Requests` 与限流提示。

### 3.3 辅助说明

| 函数/类 | 说明 |
|---|---|
| `RateLimitFilter.getOrder()` | 返回 `Ordered.HIGHEST_PRECEDENCE + 20` |
| `TokenFilter` | 9-1 的 Pre 过滤器，先校验 token 再限流 |
| `IgnoredPathFilter` | 忽略路径直接 404，不进入限流 |
| Guava `RateLimiter.create(double permitsPerSecond)` | 创建平滑突发令牌桶限流器 |

**对象转换**：无业务对象转换；限流只读写请求计数与异常信号。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 限流放在 Pre 阶段 | 在转发前拦截过量请求，保护后端服务 |
| 令牌桶限流 | 稳定速率生成令牌，允许一定突发，适合网关入口限流 |
| 静态共享限流器 | 所有请求共享同一个 `RateLimiter` 实例 |
| 单机限流局限 | 多实例部署时需按实例分摊阈值或引入分布式限流（Redis + Lua） |
| 异常作为限流信号 | 通过抛出 `RateLimitException` 终止链路，后续可统一异常处理 |

## 5. 已知问题 / 风险

- **限流阈值硬编码**：100 QPS 写死在代码中，无法按环境/接口配置，生产应配置化。
- **单机内存限流**：网关多实例时总限流阈值为 N × 100，且重启后计数清零，不能精确控制全局流量。
- **错误码不规范**：抛出未处理的 RuntimeException 返回 500，应为 429 并提供统一错误响应体。
- **全局一视同仁**：所有接口共用同一个 RateLimiter，热点接口与冷接口相互影响，应按接口/用户维度限流。
- **多实例配置不同步**：虽本滤波器无配置，但后续若改成配置化需保证各实例一致。

## 6. 建议改进方向

1. 将阈值改为配置项（`@ConfigurationProperties` 或配置中心 + `@RefreshScope`）。
2. 增加全局异常处理（`ErrorWebExceptionHandler`）把 `RateLimitException` 转为 429 与统一 JSON。
3. 生产环境采用分布式限流（如 Redis + Lua 令牌桶/滑动窗口）或集成 Spring Cloud Gateway 自带 `RequestRateLimiter`。
4. 按路由（route id）或用户维度分别限流，避免不同接口相互抢占配额。
5. 结合监控指标（限流次数、拒绝率）与告警，动态调整阈值。
