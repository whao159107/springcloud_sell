# 服务容错和 Hystrix

> 分支：`fuwu_10.1`
> 对应课程：第 10 章 服务容错 · 10-1 服务容错和Hystrix（理论，无代码改动）
> 相关文档：[服务容错与 Hystrix 理论分析](../doc/ServiceFaultToleranceAndHystrix理论分析.md)

## 1. 服务雪崩效应

微服务调用链中，如果某个下游服务变慢或不可用，上游服务的线程/连接会被大量占用等待，进而拖垮上游，故障沿调用链逐级扩散，最终导致整个系统不可用，这就是**服务雪崩效应**。

```text
Service A → Service B → Service C
C 不可用/变慢 → B 线程耗尽 → A 线程耗尽 → 整条链路雪崩
```

## 2. 服务降级

**服务降级**：当某个非核心服务不可用或响应过慢时，不再继续调用它，而是快速返回一个预设的兜底结果（fallback），保证核心流程可用。

降级策略：

- **优先核心服务**：订单、支付等核心链路优先保障；
- **非核心功能弱可用/不可用**：推荐、统计、非关键查询等可以在异常时降级；
- **快速失败**：不等待慢调用，直接返回兜底文案/缓存数据。

## 3. Hystrix 简介

Spring Cloud Hystrix 是基于 Netflix Hystrix 实现的容错组件，核心能力：

| 能力 | 说明 |
|---|---|
| 服务降级（fallback） | 调用失败、超时、被断路时执行兜底方法 |
| 依赖隔离 | 每个依赖使用独立线程池/信号量隔离，避免一个依赖拖垮全局 |
| 断路器（Circuit Breaker） | 失败率超过阈值后打开断路器，快速失败；经过一段时间后半开探测恢复 |
| 请求缓存/请求合并 | 减少重复调用（本节不展开） |
| 监控 | Hystrix Dashboard 展示调用与熔断指标 |

Hystrix 常用注解/配置：

- `@EnableCircuitBreaker`：开启熔断器；
- `@HystrixCommand(fallbackMethod = "fallback")`：为方法配置降级方法；
- `@DefaultProperties(defaultFallback = "defaultFallback")`：类级别默认降级方法；
- `commandProperties`：设置超时、熔断阈值等属性；
- `feign.hystrix.enabled: true` + `@FeignClient(fallback = ...)`：Feign 调用降级。

## 4. 典型场景（本项目 order → product）

```text
order 服务创建订单
  → productClient.listForOrder() / decreaseStock()
  → product 服务超时 / 宕机
  → 触发降级，返回兜底结果（"太拥挤了，请稍后再试~"），避免 order 线程被拖死
```

## 5. 本项目版本适配说明

本项目使用 **Spring Boot 2.5.3 + Spring Cloud 2020.0.6**。Spring Cloud Netflix 3.0.x 已移除 Netflix Hystrix（及 Hystrix Dashboard），因此后续 10-2 ~ 10-7 使用官方容错抽象 **Spring Cloud CircuitBreaker + Resilience4j** 实现，概念对照如下：

| 课程 Hystrix | 本项目 Spring Cloud CircuitBreaker / Resilience4j |
|---|---|
| `spring-cloud-starter-netflix-hystrix` | `spring-cloud-starter-circuitbreaker-resilience4j` |
| `@EnableCircuitBreaker` | Spring Boot 自动配置 `CircuitBreakerFactory`，无需注解 |
| `@HystrixCommand(fallbackMethod = "fallback")` | `CircuitBreakerFactory.create(id).run(supplier, fallback)`（或 Resilience4j `@CircuitBreaker`） |
| `@DefaultProperties(defaultFallback = ...)` | 统一兜底函数 / 默认 fallback 方法 |
| `execution.isolation.thread.timeoutInMilliseconds` | `TimeLimiterConfig.timeoutDuration` |
| `circuitBreaker.requestVolumeThreshold` | `CircuitBreakerConfig.minimumNumberOfCalls` / `slidingWindowSize` |
| `circuitBreaker.sleepWindowInMilliseconds` | `CircuitBreakerConfig.waitDurationInOpenState` |
| `circuitBreaker.errorThresholdPercentage` | `CircuitBreakerConfig.failureRateThreshold` |
| `feign.hystrix.enabled: true` | `feign.circuitbreaker.enabled: true` |
| `@FeignClient(fallback = ...)` | `@FeignClient(fallback = ...)`（保留，配合 CircuitBreaker） |
| Hystrix Dashboard + `/hystrix.stream` | Actuator + Micrometer 暴露 Resilience4j 指标 |

10-1 为理论视频，本分支仅新增文档；代码从 `fuwu_10.2` 开始。
