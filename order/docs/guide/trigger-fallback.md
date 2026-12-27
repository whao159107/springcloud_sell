# 触发降级

> 分支：`fuwu_10.2`
> 对应课程：第 10 章 服务容错 · 10-2 触发降级
> 相关文档：[HystrixController.getProductInfoList 分析](../doc/HystrixController_getProductInfoList分析.md) | [服务容错和 Hystrix](service-fault-tolerance-and-hystrix.md)

## 1. 课程做法（Hystrix）

1. `order/server/pom.xml` 增加 `spring-cloud-starter-netflix-hystrix`；
2. `OrderApplication` 增加 `@EnableCircuitBreaker` 开启熔断器；
3. 新增 `HystrixController`，在方法上使用 `@HystrixCommand(fallbackMethod = "fallback")`：

```java
@RestController
public class HystrixController {

    @HystrixCommand(fallbackMethod = "fallback")
    @GetMapping("/getProductInfoList")
    public String getProductInfoList() {
        RestTemplate restTemplate = new RestTemplate();
        return restTemplate.postForObject("http://127.0.0.1:8005/product/listForOrder",
                Arrays.asList("157875196366160022"),
                String.class);
    }

    private String fallback() {
        return "太拥挤了，请稍后再试~";
    }
}
```

4. 当 product 服务不可用/方法抛异常时，Hystrix 调用 `fallback()`，接口返回 `"太拥挤了，请稍后再试~"`。

## 2. 本项目适配（Spring Cloud CircuitBreaker + Resilience4j）

Spring Cloud 2020.0.6 已移除 Netflix Hystrix，使用 Spring Cloud CircuitBreaker 的编程式 API 实现等价降级：

1. `order/server/pom.xml` 增加依赖：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-circuitbreaker-resilience4j</artifactId>
</dependency>
```

> 无需 `@EnableCircuitBreaker`：引入 starter 后自动配置 `CircuitBreakerFactory` Bean（Resilience4j 实现）。

2. `HystrixController`：

```java
@RestController
public class HystrixController {

    @Autowired
    private CircuitBreakerFactory circuitBreakerFactory;

    @GetMapping("/getProductInfoList")
    public String getProductInfoList() {
        CircuitBreaker circuitBreaker = circuitBreakerFactory.create("getProductInfoList");
        return circuitBreaker.run(() -> {
            RestTemplate restTemplate = new RestTemplate();
            return restTemplate.postForObject("http://127.0.0.1:8080/product/listForOrder",
                    Arrays.asList("157875196366160022"),
                    String.class);
        }, throwable -> fallback());
    }

    private String fallback() {
        return "太拥挤了，请稍后再试~";
    }
}
```

> 差异说明：课程 product 端口为 8005；本项目 product 端口为 8080，调用地址已按本项目修改。
> 课程 `@HystrixCommand(fallbackMethod = "fallback")` 对应本项目 `circuitBreakerFactory.create(id).run(业务逻辑, 兜底函数)`。

## 3. 测试

前置：Eureka、Config、product（8080）、order（8082）已启动。

```bash
# 1. product 正常：返回商品列表 JSON
curl "http://localhost:8082/getProductInfoList"

# 2. 停掉 product 服务（或模拟连接异常）后再访问：触发降级，返回兜底文案
curl "http://localhost:8082/getProductInfoList"
# 输出：太拥挤了，请稍后再试~
```

> 说明：也可以像课程一样在方法体中临时 `throw new RuntimeException("发送异常了")` 来验证降级，验证后删除。

## 4. Hystrix 与 Spring Cloud CircuitBreaker 对照

| 能力 | 课程 Hystrix | 本项目 Spring Cloud CircuitBreaker |
|---|---|---|
| 依赖 | `spring-cloud-starter-netflix-hystrix` | `spring-cloud-starter-circuitbreaker-resilience4j` |
| 开启 | `@EnableCircuitBreaker` | 自动配置 `CircuitBreakerFactory` |
| 声明降级 | `@HystrixCommand(fallbackMethod = "fallback")` | `circuitBreaker.run(supplier, throwable -> fallback())` |
| 降级触发条件 | 抛异常、超时、熔断打开、线程池满 | 抛异常、超时（TimeLimiter）、熔断打开 |
| 默认超时 | 1000ms | Resilience4j TimeLimiter 默认 1000ms |

## 5. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `order/server/pom.xml` | 增加 `spring-cloud-starter-circuitbreaker-resilience4j` |
| `order/server/src/main/java/com/imooc/order/controller/HystrixController.java` | 新增降级示例接口 `/getProductInfoList` 与 `fallback()` |
