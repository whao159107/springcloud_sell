# 探讨断路器模式

> 分支：`fuwu_10.4`
> 对应课程：第 10 章 服务容错 · 10-4 探讨断路器模式
> 相关文档：[断路器模式分析](../doc/CircuitBreaker分析.md) | [超时设置](timeout-config.md)

## 1. 断路器模式

断路器（Circuit Breaker）在调用链路上扮演“保险丝”的角色，有三种状态：

| 状态 | 说明 |
|---|---|
| 关闭 Closed | 正常放行请求，并统计成功/失败；在滑动窗口内失败率达到阈值且请求量足够时打开 |
| 打开 Open | 不再调用下游，直接走降级快速失败；经过休眠时间后进入半开 |
| 半开 Half-Open | 放行少量探测请求；若成功则恢复关闭，若失败则重新打开 |

Hystrix 断路器关键参数：

| 参数 | 本例取值 | 含义 |
|---|---|---|
| `circuitBreaker.enabled` | true | 开启断路器 |
| `circuitBreaker.requestVolumeThreshold` | 10 | 滑动窗口内最少请求数，达到后才计算失败率 |
| `circuitBreaker.errorThresholdPercentage` | 60 | 失败率超过 60% 打开断路器 |
| `circuitBreaker.sleepWindowInMilliseconds` | 10000 | 打开后 10 秒进入半开状态 |

## 2. 课程做法

```java
@HystrixCommand(commandProperties = {
        @HystrixProperty(name = "circuitBreaker.enabled", value = "true"),
        @HystrixProperty(name = "circuitBreaker.requestVolumeThreshold", value = "10"),
        @HystrixProperty(name = "circuitBreaker.sleepWindowInMilliseconds", value = "10000"),
        @HystrixProperty(name = "circuitBreaker.errorThresholdPercentage", value = "60")
})
@GetMapping("/getProductInfoList")
public String getProductInfoList(@RequestParam("number") Integer number) {
    if (number % 2 == 0) {
        return "success";
    }
    RestTemplate restTemplate = new RestTemplate();
    return restTemplate.postForObject("http://127.0.0.1:8005/product/listForOrder",
            Arrays.asList("157875196366160022"), String.class);
}
```

- product 接口休眠 2 秒，Hystrix 默认超时 1 秒，因此奇数请求超时算失败，偶数请求返回 `success`；
- 用奇数/偶数请求测试失败率超过 60% 后断路器打开，后续请求直接走降级；10 秒后进入半开试探。

## 3. 本项目适配（Resilience4j）

### 3.1 断路器参数配置

`order/.../config/Resilience4jConfig.java`：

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

### 3.2 控制器

`HystrixController.getProductInfoList(@RequestParam("number") Integer number)`：

- 整个方法逻辑放入 `circuitBreaker.run(...)`：
  - `number % 2 == 0` → 返回 `"success"`（算成功调用）；
  - 奇数 → `RestTemplate` 调用 product（休眠 2 秒，超过 1 秒超时，算失败调用）；
- 失败/熔断打开时统一返回 `defaultFallback()` 的 `"默认提示：太拥挤了，请稍后再试~~"`。

> 注意：10-4 为了能用超时制造失败，将超时改回默认 1000ms（10-3 中 getProductInfoList 的 3000ms 已移除）。

## 4. 测试

前置：Eureka、Config、product（8080，含 2 秒休眠）、order（8082）已启动并重新编译。

```bash
# 1. 偶数请求：正常返回 success
curl "http://localhost:8082/getProductInfoList?number=2"

# 2. 连续发 10 次奇数请求（每次超时 1 秒触发降级）：失败率达到阈值后断路器打开
for i in $(seq 1 10); do curl "http://localhost:8082/getProductInfoList?number=1"; echo; done

# 3. 断路器已打开：此时连偶数请求也会直接走降级（快速返回，不再执行方法体）
curl "http://localhost:8082/getProductInfoList?number=2"

# 4. 等待 10 秒休眠窗口后进入半开状态，再访问偶数请求应恢复正常返回 success
sleep 10
curl "http://localhost:8082/getProductInfoList?number=2"
```

## 5. Hystrix 与 Resilience4j 断路器参数对照

| Hystrix 参数 | Resilience4j CircuitBreakerConfig |
|---|---|
| `circuitBreaker.enabled=true` | CircuitBreakerConfig 启用（默认启用） |
| `circuitBreaker.requestVolumeThreshold=10` | `slidingWindowSize(10)` + `minimumNumberOfCalls(10)` |
| `circuitBreaker.errorThresholdPercentage=60` | `failureRateThreshold(60)` |
| `circuitBreaker.sleepWindowInMilliseconds=10000` | `waitDurationInOpenState(Duration.ofSeconds(10))` |
| 半开探测请求数（默认 1） | `permittedNumberOfCallsInHalfOpenState(5)` |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `order/server/src/main/java/com/imooc/order/config/Resilience4jConfig.java` | 配置断路器阈值、窗口、休眠时间及超时 |
| `order/server/src/main/java/com/imooc/order/controller/HystrixController.java` | `getProductInfoList` 增加 `number` 参数，演示断路器打开/恢复 |
