# HystrixController.getProductInfoList 函数分析

> 所属类：`com.imooc.order.controller.HystrixController`
> 功能：通过 Spring Cloud CircuitBreaker 调用商品服务查询商品列表，调用失败/超时时执行 fallback 降级
> 对应视频：第 10 章 服务容错 · 10-2 触发降级
> 相关文档：[触发降级](../docs/guide/trigger-fallback.md)

---

## 1. 概述

- 函数定位：HTTP 入口 `/getProductInfoList`，演示服务降级：

```text
GET /getProductInfoList
  → HystrixController.getProductInfoList()
  → circuitBreakerFactory.create("getProductInfoList")
  → CircuitBreaker.run(supplier, fallbackFunction)
        ├─ 正常：RestTemplate POST http://127.0.0.1:8080/product/listForOrder
        │        → product 服务返回商品列表 JSON
        └─ 异常/超时：throwable -> fallback()
                 → 返回 "太拥挤了，请稍后再试~"
```

- 核心区别：

| 维度 | 课程 Hystrix | 本项目 Spring Cloud CircuitBreaker + Resilience4j |
|---|---|---|
| 声明方式 | 注解 `@HystrixCommand(fallbackMethod = "fallback")` | 编程式 `circuitBreaker.run(supplier, fallback)` |
| 开启熔断 | `@EnableCircuitBreaker` | 自动配置 `CircuitBreakerFactory` Bean |
| 超时控制 | Hystrix 内置线程池超时（默认 1000ms） | Resilience4j `TimeLimiter`（默认 1000ms） |
| 降级方法 | `fallbackMethod` 反射调用 | `Function<Throwable, T>` 兜底函数 |
| 依赖 | `spring-cloud-starter-netflix-hystrix`（已移除） | `spring-cloud-starter-circuitbreaker-resilience4j` |

- 命令示例：

```bash
curl "http://localhost:8082/getProductInfoList"
# product 正常 → 商品 JSON；product 不可用 → 太拥挤了，请稍后再试~
```

- 限制条件：`RestTemplate` 直接访问 `127.0.0.1:8080`（未经过服务发现/负载均衡），仅用于容错演示；product 服务不可用或超时才会进入 fallback。

## 2. 主流程图

### 2.1 调用与降级流程

![调用与降级流程](pic/HystrixController_getProductInfoList_flow.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `HystrixController.getProductInfoList()` | 是 | 展开分析 | 入口函数，组装 CircuitBreaker 调用与降级函数 |
| `HystrixController.fallback()` | 否 | 汇总表格 | 返回兜底文案，无分支 |
| `CircuitBreakerFactory.create()` / `CircuitBreaker.run()` | 是 | 框架说明 | Spring Cloud CircuitBreaker 核心 API |

### 3.1 HystrixController.getProductInfoList（29-38 行）

```java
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
```

**要点**：

- **创建 CircuitBreaker**：`circuitBreakerFactory.create("getProductInfoList")` 以方法名作为熔断器 id，对应课程 `@HystrixCommand` 默认 commandKey 为方法名；
- **业务调用**：`Supplier` 中新建 `RestTemplate` 并 POST `http://127.0.0.1:8080/product/listForOrder`，请求体为商品 id 列表 `["157875196366160022"]`；
- **降级函数**：`throwable -> fallback()` 作为 `Function<Throwable, String>` 传入，抛异常、超时或熔断打开时执行，返回 `"太拥挤了，请稍后再试~"`；
- **执行模型**：Spring Cloud CircuitBreaker 的 `Resilience4JCircuitBreaker.run` 会把 `Supplier` 提交到线程池并通过 `TimeLimiter` 控制超时，再用 Resilience4j `CircuitBreaker` 装饰，等价于 Hystrix 的线程隔离 + 超时 + 熔断 + 降级；
- **异常被吞掉**：兜底函数接管异常，接口正常返回 200 与兜底文案，调用方无感知下游故障。

#### 流程图

![调用与降级流程](pic/HystrixController_getProductInfoList_flow.svg)

### 3.2 框架关键类说明

| 类/方法 | 作用 |
|---|---|
| `CircuitBreakerFactory` | Spring Cloud CircuitBreaker 抽象工厂，`Resilience4JCircuitBreakerFactory` 由 starter 自动配置 |
| `CircuitBreaker.run(Supplier<T>, Function<Throwable,T>)` | 执行受保护逻辑，失败/超时/熔断时调用 fallback |
| `Resilience4JCircuitBreaker` | 组合 `TimeLimiter`（线程池 Future 超时）与 Resilience4j `CircuitBreaker` |
| `TimeLimiterConfig` | 超时配置，默认 1000ms（后续 10-3 调整） |
| `RestTemplate` | 同步 HTTP 客户端，直连 product `8080` 端口 |

### 辅助函数

| 函数 | 说明 |
|---|---|
| `HystrixController.fallback()`（40-42 行） | 返回固定降级文案 `"太拥挤了，请稍后再试~"` |

**对象转换**：无对象转换，`postForObject(String.class)` 直接返回商品 JSON 字符串。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 降级隔离故障 | 下游异常时不向上抛出，而是返回兜底结果，保护调用方线程与体验 |
| 以方法名作为熔断器 id | `"getProductInfoList"` 后续可用于按命令配置超时/熔断阈值 |
| 编程式 API 替代注解 | Spring Cloud CircuitBreaker 用 `run` 显式包裹受保护代码，逻辑更直观 |
| 默认超时 1000ms | Resilience4j TimeLimiter 默认 1 秒，超时同样触发 fallback |

## 5. 已知问题 / 风险

- **硬编码地址与端口**：`http://127.0.0.1:8080` 写死在代码中，未使用服务发现/Feign；生产应改为通过服务名与负载均衡访问。
- **每次新建 RestTemplate**：每次请求 `new RestTemplate()` 无法复用连接池，性能差；应注入单例 Bean。
- **fallback 无误差信息**：所有异常统一返回同一文案，不区分超时、连接失败、被熔断，排查困难。
- **降级掩盖业务异常**：所有 Throwable 都进入 fallback，若业务代码本身有 Bug 也会被降级掩盖，应限定降级异常范围或记录日志。
- **无监控指标**：当前没有暴露熔断/失败统计，后续 10-7 通过 Actuator/Micrometer 观察。
- **接口无鉴权/限流**：演示接口直接暴露，生产需结合网关鉴权与限流控制。

## 6. 建议改进方向

1. 将 `RestTemplate` 改为注入配置好的 Bean，或直接使用现有 Feign 客户端调用 product。
2. 调用地址使用服务名 `product`（Eureka + LoadBalancer）而非硬编码 IP/端口。
3. fallback 中记录触发原因与 traceId（结合第 11 章 Sleuth），便于定位问题。
4. 针对不同异常返回差异化兜底（如超时提示稍后重试、熔断提示系统繁忙）。
5. 后续在 10-3 ~ 10-7 中完善超时、熔断阈值、Feign 降级与指标监控。
