# 断路器模式分析

> 所属类：`com.imooc.order.controller.HystrixController`、`com.imooc.order.config.Resilience4jConfig`
> 功能：配置并验证断路器模式（失败率阈值、滑动窗口、休眠窗口、半开探测）
> 对应视频：第 10 章 服务容错 · 10-4 探讨断路器模式
> 相关文档：[探讨断路器模式](../docs/guide/circuit-breaker.md)

---

## 1. 概述

- 函数定位：`HystrixController.getProductInfoList(number)` 通过 CircuitBreaker 执行调用，断路器参数由 `Resilience4jConfig` 提供：

```text
GET /getProductInfoList?number=N
  → HystrixController.getProductInfoList(number)
  → circuitBreakerFactory.create("getProductInfoList")（读取 Resilience4jConfig）
  → CircuitBreaker.run(supplier, throwable -> defaultFallback())
        supplier：number 偶数 → "success"
                  number 奇数 → RestTemplate 调 product（休眠 2s > 超时 1s → TimeoutException 失败）
      断路器统计：滑动窗口 10 次调用、失败率 ≥ 60% → 打开
      打开期间：所有请求直接走 defaultFallback()，不再执行 supplier
      10 秒后：半开，允许探测请求，成功恢复关闭
```

- 核心区别：

| 维度 | 课程 Hystrix | 本项目 Resilience4j |
|---|---|---|
| 配置方式 | `@HystrixCommand(commandProperties = @HystrixProperty(...))` | `CircuitBreakerConfig.custom()...` |
| 请求量阈值 | `requestVolumeThreshold=10` | `minimumNumberOfCalls(10)` + `slidingWindowSize(10)` |
| 错误率阈值 | `errorThresholdPercentage=60` | `failureRateThreshold(60)` |
| 休眠窗口 | `sleepWindowInMilliseconds=10000` | `waitDurationInOpenState(Duration.ofSeconds(10))` |
| 失败判定 | 异常/超时/线程池拒绝 | 异常/超时（TimeLimiter） |
| 测试入口 | `/getProductInfoList?number=N` | 同左 |

- 命令示例：

```bash
for i in $(seq 1 10); do curl "http://localhost:8082/getProductInfoList?number=1"; echo; done
curl "http://localhost:8082/getProductInfoList?number=2"
```

- 限制条件：需要 product 服务保持 10-3 加入的 `Thread.sleep(2000)`，且 `TimeLimiterConfig` 超时为 1000ms 才能稳定制造超时失败；断路器是单机内存状态，不跨实例共享。

## 2. 主流程图

### 2.1 断路器状态流转

![断路器状态流转](pic/CircuitBreaker_states.svg)

### 2.2 getProductInfoList 断路器判定流程

![getProductInfoList 断路器判定流程](pic/CircuitBreaker_flow.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `Resilience4jConfig.defaultCustomizer()` | 是 | 展开分析 | 断路器阈值与超时配置 |
| `HystrixController.getProductInfoList(Integer)` | 是 | 展开分析 | 用奇偶 number 制造成功/失败，触发断路器状态变化 |
| `defaultFallback()` / `fallback()` | 否 | 汇总表格 | 固定降级文案 |

### 3.1 Resilience4jConfig.defaultCustomizer（24-43 行）

```java
@Bean
public Customizer<Resilience4JCircuitBreakerFactory> defaultCustomizer() {
    return factory -> factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
            .timeLimiterConfig(TimeLimiterConfig.custom()
                    .timeoutDuration(Duration.ofMillis(1000))
                    .build())
            .circuitBreakerConfig(CircuitBreakerConfig.custom()
                    .failureRateThreshold(60)
                    .slidingWindowSize(10)
                    .minimumNumberOfCalls(10)
                    .waitDurationInOpenState(Duration.ofSeconds(10))
                    .permittedNumberOfCallsInHalfOpenState(5)
                    .build())
            .build());
}
```

**要点**：

- **超时 1000ms**：product 休眠 2000ms，因此奇数请求会稳定超时失败，用于推高失败率；
- **统计窗口**：`slidingWindowSize(10)` 默认 COUNT_BASED 滑动窗口大小为 10 次调用，`minimumNumberOfCalls(10)` 表示至少 10 次调用后才评估失败率（对应 Hystrix `requestVolumeThreshold`）；
- **失败率阈值**：`failureRateThreshold(60)` 即失败率 ≥60% 时打开断路器（对应 `errorThresholdPercentage=60`）；
- **休眠窗口**：`waitDurationInOpenState(Duration.ofSeconds(10))` 打开 10 秒后转入半开（对应 `sleepWindowInMilliseconds=10000`）；
- **半开探测**：`permittedNumberOfCallsInHalfOpenState(5)` 半开放行 5 次探测请求，成功则关闭、失败则重新打开。

### 3.2 HystrixController.getProductInfoList（30-42 行）

```java
@GetMapping("/getProductInfoList")
public String getProductInfoList(@RequestParam("number") Integer number) {
    CircuitBreaker circuitBreaker = circuitBreakerFactory.create("getProductInfoList");
    return circuitBreaker.run(() -> {
        if (number % 2 == 0) {
            return "success";
        }
        RestTemplate restTemplate = new RestTemplate();
        return restTemplate.postForObject("http://127.0.0.1:8080/product/listForOrder",
                Arrays.asList("157875196366160022"),
                String.class);
    }, throwable -> defaultFallback());
}
```

**要点**：

- **整体包裹**：与课程 `@HystrixCommand` 包裹整个方法一致，偶数的 `"success"` 也在 CircuitBreaker 内执行并计入成功统计；
- **偶数成功 / 奇数失败**：奇数调用 product 休眠 2 秒，超过 1000ms 超时后 `TimeLimiter` 抛出 `TimeoutException`，进入 fallback 并被断路器计为失败；
- **断路器打开后的表现**：状态为 Open 时 Resilience4j 直接拒绝调用并抛出 `CallNotPermittedException`，`run` 走 fallback，因此偶数请求也返回兜底文案；
- **半开恢复**：休眠 10 秒后进入 HALF_OPEN，再次请求若成功则恢复 CLOSED。

#### 流程图

![getProductInfoList 断路器判定流程](pic/CircuitBreaker_flow.svg)

### 辅助说明

| 函数/类 | 说明 |
|---|---|
| `defaultFallback()`（54-56 行） | 返回 `"默认提示：太拥挤了，请稍后再试~~"` |
| `fallback()`（47-49 行） | 返回 `"太拥挤了，请稍后再试~"` |
| `CallNotPermittedException` | 断路器打开时 Resilience4j 抛出，被 fallback 捕获 |
| `slidingWindowType` 默认 COUNT_BASED | 基于最近 N 次调用统计失败率 |

**对象转换**：无业务对象转换。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 断路器保护下游 | 下游持续失败时快速失败，避免请求堆积与雪崩 |
| 三态流转 | Closed 统计 → Open 快速失败 → Half-Open 探测恢复 |
| 阈值需请求量支撑 | `minimumNumberOfCalls` 防止少量请求偶然失败就熔断 |
| 超时是失败来源 | 本题通过超时触发失败，与 10-3 超时设置配合 |
| 恢复机制 | 休眠窗口后半开探测，避免永久熔断 |

## 5. 已知问题 / 风险

- **单机状态**：Resilience4j 断路器状态保存在当前 JVM 内存，多实例部署时各实例独立统计；订单服务多实例场景需结合实例维度或集中监控判断。
- **配置写在代码中**：阈值、窗口、休眠时间都写在 `Resilience4jConfig` 中，修改需重新编译（10-5 将部分配置迁移到 YAML）。
- **测试依赖 sleep**：依赖 product 的 2 秒休眠与 1 秒超时配合，修改任一方都会影响演示；生产不应保留演示休眠。
- **断路器打开期间无兜底数据**：fallback 只返回固定文案，没有缓存/降级数据；用户体验有限。
- **忽略异常类型**：成功/失败只按是否抛异常统计，业务异常也会计入失败率，应按需忽略特定异常。
- **无指标可视化**：当前无法直观看到断路器状态与失败率，需 10-7 或监控组件观察。

## 6. 建议改进方向

1. 10-5 将超时等配置项迁移到 YAML/配置中心，实现可配置化。
2. 细化失败统计：对业务异常配置 `ignoreExceptions`，只统计系统/超时失败。
3. 接入 Micrometer/Actuator 暴露断路器状态与失败率，配合 Grafana/告警。
4. 为不同依赖设置不同的断路器实例与阈值。
5. 降级时返回可用的缓存数据或默认列表，提升用户体验。
