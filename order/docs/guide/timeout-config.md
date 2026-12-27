# 超时设置

> 分支：`fuwu_10.3`
> 对应课程：第 10 章 服务容错 · 10-3 超时设置
> 相关文档：[Resilience4j 超时配置分析](../doc/Resilience4jConfig_timeout分析.md) | [触发降级](trigger-fallback.md)

## 1. 为什么需要超时

当下游服务处理过慢时，调用方线程会一直阻塞等待；设置合理超时时间，超时后立即降级（fallback），避免线程被慢调用耗尽，引发雪崩。

- Hystrix 默认超时时间：**1000ms**（`execution.isolation.thread.timeoutInMilliseconds`）；
- Resilience4j TimeLimiter 默认超时时间：**1000ms**。

## 2. 课程做法

1. 在 product 的 `ProductController.listForOrder` 中加入 `Thread.sleep(2000)` 模拟慢接口；
2. `HystrixController` 增加类级默认降级方法：

```java
@RestController
@DefaultProperties(defaultFallback = "defaultFallback")
public class HystrixController {

    @HystrixCommand(fallbackMethod = "fallback")
    @GetMapping("/getProductInfoList")
    public String getProductInfoList() { ... }

    private String fallback() { return "太拥挤了，请稍后再试~"; }

    private String defaultFallback() { return "默认提示：太拥挤了，请稍后再试~~"; }
}
```

3. 默认 1000ms 超时下，调用 2000ms 的接口触发降级，返回 `"默认提示：太拥挤了，请稍后再试~~"`；
4. 为 `getProductInfoList` 设置 3000ms 超时：

```java
@HystrixCommand(commandProperties = {
        @HystrixProperty(name = "execution.isolation.thread.timeoutInMilliseconds", value = "3000")
})
```

接口 2 秒返回，未超时，正常返回商品数据。

## 3. 本项目适配（Resilience4j）

### 3.1 product 模拟慢接口

`product/.../ProductController.listForOrder` 增加 2 秒休眠：

```java
try {
    Thread.sleep(2000);
} catch (InterruptedException e) {
    Thread.currentThread().interrupt();
}
```

### 3.2 默认降级方法

`HystrixController` 增加 `defaultFallback()`，降级函数改为调用它：

```java
return circuitBreaker.run(() -> { ... }, throwable -> defaultFallback());

private String defaultFallback() {
    return "默认提示：太拥挤了，请稍后再试~~";
}
```

### 3.3 超时配置

`order/.../config/Resilience4jConfig.java` 通过 `Customizer<Resilience4JCircuitBreakerFactory>` 为 `getProductInfoList` 设置 3000ms 超时，其余命令默认 1000ms：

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

> 课程中的 `execution.isolation.thread.timeoutInMilliseconds` 对应本项目 `TimeLimiterConfig.timeoutDuration`；
> 10-5 会将该配置迁移到 YAML 配置项。

## 4. 测试

前置：Eureka、Config、product（8080）、order（8082）已启动（修改后需重新编译并重启 product、order）。

```bash
# 1. getProductInfoList 超时 3000ms，product 休眠 2000ms → 正常返回商品数据（耗时约 2 秒）
curl -w "\n耗时: %{time_total}s\n" "http://localhost:8082/getProductInfoList"

# 2. 验证默认超时 1000ms：可临时把 Resilience4jConfig 中 getProductInfoList 的 3000L 改为 1000L
#    重启 order 后访问，2 秒未返回即超时，返回：
#    默认提示：太拥挤了，请稍后再试~~
curl "http://localhost:8082/getProductInfoList"
```

## 5. 课程 Hystrix 与本项目 Resilience4j 对照

| 能力 | 课程 Hystrix | 本项目 Resilience4j |
|---|---|---|
| 默认超时 | 1000ms | 1000ms（TimeLimiterConfig 默认值） |
| 配置超时 | `@HystrixProperty(name="execution.isolation.thread.timeoutInMilliseconds", value="3000")` | `TimeLimiterConfig.custom().timeoutDuration(Duration.ofMillis(3000))` |
| 默认降级 | `@DefaultProperties(defaultFallback = "defaultFallback")` | 降级函数统一返回 `defaultFallback()` |
| 超时表现 | 触发 fallback | 触发 fallback |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `product/server/src/main/java/com/imooc/product/controller/ProductController.java` | `listForOrder` 增加 2 秒休眠模拟慢接口 |
| `order/server/src/main/java/com/imooc/order/controller/HystrixController.java` | 降级改用 `defaultFallback()` |
| `order/server/src/main/java/com/imooc/order/config/Resilience4jConfig.java` | 配置 `getProductInfoList` 超时 3000ms、默认 1000ms |
