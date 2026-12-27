# Resilience4j 超时配置分析

> 所属类：`com.imooc.order.config.Resilience4jConfig`、`com.imooc.order.controller.HystrixController`
> 功能：为 CircuitBreaker 命令配置超时时间（默认 1000ms，getProductInfoList 3000ms），超时触发默认降级
> 对应视频：第 10 章 服务容错 · 10-3 超时设置
> 相关文档：[超时设置](../docs/guide/timeout-config.md)

---

## 1. 概述

- 函数定位：超时配置通过 `Customizer` 注入到 `Resilience4JCircuitBreakerFactory`，运行时由 `Resilience4JCircuitBreaker.run()` 使用 `TimeLimiter` 控制调用时间：

```text
GET /getProductInfoList
  → HystrixController.getProductInfoList()
  → circuitBreakerFactory.create("getProductInfoList")
       → Resilience4jConfig.defaultCustomizer 提供 TimeLimiterConfig(timeout=3000ms)
  → CircuitBreaker.run(supplier, throwable -> defaultFallback())
       → 线程池执行 supplier：RestTemplate POST product /listForOrder（product 休眠 2000ms）
       ├─ 2000ms 内完成 → 返回商品 JSON
       └─ 超过 timeoutInMilliseconds → TimeoutException → defaultFallback()
               → "默认提示：太拥挤了，请稍后再试~~"
```

- 核心区别：

| 维度 | 课程 Hystrix | 本项目 Spring Cloud CircuitBreaker + Resilience4j |
|---|---|---|
| 超时默认值 | 1000ms | 1000ms（`TimeLimiterConfig` 默认） |
| 超时配置方式 | `@HystrixCommand(commandProperties = @HystrixProperty(...))` | `Resilience4JConfig` 的 `Customizer` 设置 `TimeLimiterConfig` |
| 超时属性名 | `execution.isolation.thread.timeoutInMilliseconds` | `TimeLimiterConfig.timeoutDuration` |
| 默认降级 | `@DefaultProperties(defaultFallback = "defaultFallback")` | 降级函数统一调 `defaultFallback()` |
| 超时后行为 | 中断执行并走降级 | `TimeLimiter` 取消 Future 并抛 `TimeoutException`，走 fallback |

- 命令示例：

```bash
# product 休眠 2 秒，getProductInfoList 超时配置 3 秒 → 成功返回商品数据
curl "http://localhost:8082/getProductInfoList"
```

- 限制条件：超时时间需大于下游正常耗时且小于上游可接受等待时间；10-3 的超时配置写在 Java 代码中，10-5 会迁移到 YAML 配置项。

## 2. 主流程图

### 2.1 超时判定与降级流程

![超时判定与降级流程](pic/Timeout_timeoutFlow.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `Resilience4jConfig.defaultCustomizer()` | 是 | 展开分析 | 超时配置核心：按命令 id 设置 TimeLimiterConfig |
| `HystrixController.getProductInfoList()` | 是 | 展开分析 | 通过 CircuitBreaker 执行调用并使用 defaultFallback |
| `HystrixController.defaultFallback()` | 否 | 汇总表格 | 返回默认降级文案 |
| `ProductController.listForOrder()` | 否 | 汇总说明 | 10-3 为验证超时增加了 2 秒休眠 |

### 3.1 Resilience4jConfig.defaultCustomizer（22-32 行）

```java
@Bean
public Customizer<Resilience4JCircuitBreakerFactory> defaultCustomizer() {
    return factory -> factory.configureDefault(id -> {
        long timeoutInMilliseconds = "getProductInfoList".equals(id) ? 3000L : 1000L;
        return new Resilience4JConfigBuilder(id)
                .timeLimiterConfig(TimeLimiterConfig.custom()
                        .timeoutDuration(Duration.ofMillis(timeoutInMilliseconds))
                        .build())
                .build();
    });
}
```

**要点**：

- **Customizer 机制**：Spring Cloud CircuitBreaker 在创建 `Resilience4JCircuitBreakerFactory` 后会回调所有 `Customizer<Resilience4JCircuitBreakerFactory>` Bean，这里通过 `configureDefault` 按命令 id 生成默认配置；
- **按命令区分超时**：`"getProductInfoList".equals(id)` 时超时 3000ms，其他命令 1000ms，对应课程在 `getProductInfoList` 上单独配置 `@HystrixProperty`；
- **TimeLimiterConfig**：`timeoutDuration(Duration.ofMillis(...))` 设置超时时间；未显式配置时 Resilience4j 默认 1000ms；
- **生效方式**：`Resilience4JCircuitBreaker.run` 使用 `TimeLimiter.decorateFutureSupplier` 包装线程池中的 Future，超时抛出 `TimeoutException` 并进入 fallback。

### 3.2 HystrixController.getProductInfoList（29-38 行）

```java
@GetMapping("/getProductInfoList")
public String getProductInfoList() {
    CircuitBreaker circuitBreaker = circuitBreakerFactory.create("getProductInfoList");
    return circuitBreaker.run(() -> {
        RestTemplate restTemplate = new RestTemplate();
        return restTemplate.postForObject("http://127.0.0.1:8080/product/listForOrder",
                Arrays.asList("157875196366160022"),
                String.class);
    }, throwable -> defaultFallback());
}
```

**要点**：

- **降级方法切换**：10-2 使用 `fallback()`（"太拥挤了，请稍后再试~"），10-3 改为 `defaultFallback()`（"默认提示：太拥挤了，请稍后再试~~"），对应课程 `@DefaultProperties(defaultFallback = "defaultFallback")`；
- **超时与异常统一兜底**：无论是 `TimeoutException` 还是调用异常，都由 `defaultFallback()` 返回兜底文案；
- **product 慢接口验证**：`ProductController.listForOrder`（100-115 行）增加 `Thread.sleep(2000)`，2000ms < 3000ms 时成功，> 默认 1000ms 时超时；
- **默认降级方法**：`defaultFallback()`（50-52 行）返回 `"默认提示：太拥挤了，请稍后再试~~"`。

#### 流程图

![超时判定与降级流程](pic/Timeout_timeoutFlow.svg)

### 辅助说明

| 类/方法 | 说明 |
|---|---|
| `TimeLimiterConfig.custom().timeoutDuration(...)` | 构造自定义超时配置 |
| `Resilience4JConfigBuilder` | 组装 CircuitBreakerConfig 与 TimeLimiterConfig |
| `HystrixController.fallback()`（43-45 行） | 10-2 的指定降级方法，本分支保留但未使用 |
| `ProductController.listForOrder`（101-115 行） | 增加 `Thread.sleep(2000)` 模拟慢接口，捕获 `InterruptedException` 后恢复中断标记 |

**对象转换**：无业务对象转换；超时控制仅作用于线程执行时间。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 超时是容错的第一道防线 | 避免线程无限等待，及时释放资源 |
| 超时值按命令配置 | 不同接口耗时不同，可为慢接口单独放宽超时（如 3000ms） |
| 超时即降级 | 超时异常统一由 fallback 兜底，返回可接受结果 |
| Configuration as Code | 10-3 通过 `Customizer` 在代码中配置，后续 10-5 迁移到 YAML 便于运维 |
| 与 Hystrix 参数对应 | `timeoutInMilliseconds` ↔ `TimeLimiterConfig.timeoutDuration` |

## 5. 已知问题 / 风险

- **超时与下游耗时耦合**：超时设置过短会误降级正常慢请求，过长会占用线程；需结合压测确定，且下游变慢时固定超时可能持续触发降级。
- **Thread.sleep 模拟代码**：10-3 在 product 接口中加了固定 2 秒休眠，属于演示代码，生产不可保留。
- **异常类型不区分**：默认降级未区分超时与业务异常，返回相同提示。
- **硬编码超时值**：3000L/1000L 写在代码中，调整需要重新编译发布（10-5 解决）。
- **线程池隔离开销**：CircuitBreaker.run 通过线程池执行 supplier，带来线程切换开销，需合理配置线程池。
- **异步返回值注意**：RestController 直接返回 String，若业务本身是异步（CompletableFuture）需注意 `CircuitBreaker.run` 的等待语义。

## 6. 建议改进方向

1. 10-5 将超时配置迁移到 YAML（配置中心），支持动态调整。
2. 超时时间按接口 SLA 分级，并与连接超时/读取超时协同配置。
3. 降级文案区分超时、异常、熔断等不同原因，并记录日志与指标。
4. 为演示用 `Thread.sleep` 添加注释并确保上线前移除。
5. 通过压测验证超时阈值，结合监控持续调优。
