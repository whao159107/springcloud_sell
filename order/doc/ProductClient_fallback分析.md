# ProductClient 与 Feign 降级分析

> 所属类：`com.imooc.product.client.ProductClient`（含 `ProductClientFallback`）
> 功能：Feign 客户端开启 CircuitBreaker 后，调用 product 失败时执行 `ProductClientFallback` 中的降级实现
> 对应视频：第 10 章 服务容错 · 10-6 feign-hystrix的使用
> 相关文档：[feign-hystrix 的使用](../docs/guide/feign-circuitbreaker.md)

---

## 1. 概述

- 函数定位：Feign 声明式调用与降级链路：

```text
order ClientController / OrderServiceImpl
  → ProductClient（Feign 代理）
      → FeignCircuitBreakerInvocationHandler
      → CircuitBreaker.run(实际 Feign 调用, fallbackFunction)
           ├─ 成功：POST http://product/product/listForOrder 等 → 返回 product 响应
           └─ 失败/超时/熔断：fallback 实例 = Spring 容器中的
                ProductClientFallback Bean → 返回 null / 空实现
```

- 核心区别：

| 维度 | 课程 Hystrix 集成 | 本项目 OpenFeign 3.0 + Spring Cloud CircuitBreaker |
|---|---|---|
| 开启属性 | `feign.hystrix.enabled: true` | `feign.circuitbreaker.enabled: true` |
| 降级注解 | `@FeignClient(fallback = ProductClientFallback.class)` | 同左 |
| 底层实现 | `HystrixTargeter` + Hystrix Command | `FeignCircuitBreakerTargeter` + `CircuitBreakerFactory` |
| 降级 Bean 扫描 | `@ComponentScan(basePackages = "com.imooc")` | 同左 |
| 依赖 | `spring-cloud-starter-netflix-hystrix` | `spring-cloud-starter-circuitbreaker-resilience4j` |

- 命令示例：

```bash
curl "http://localhost:8082/getProductList"
# product 正常 → 日志输出商品列表；product 停止 → 日志 response=null，接口返回 ok
```

- 限制条件：`ProductClientFallback` 使用 `@Component` 且需被 Spring 扫描；`product-client` 为公共模块，被多个服务依赖时需注意 fallback 只应在启用 Feign CircuitBreaker 的服务中生效；当前降级实现返回 `null`/空操作，仅作演示。

## 2. 主流程图

### 2.1 Feign 调用与降级流程

![Feign 调用与降级流程](pic/FeignCircuitBreaker_flow.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `ProductClient` 接口方法 | 是 | 展开说明 | `@FeignClient` 声明 `fallback`，定义远程调用契约 |
| `ProductClientFallback.productMsg/listForOrder/decreaseStock` | 是 | 展开分析 | Feign 调用失败时执行的降级实现 |
| `OrderApplication` `@ComponentScan` | 是 | 展开说明 | 让 `com.imooc.product.client` 包下的降级 Bean 被注册 |
| `bootstrap.yml` `feign.circuitbreaker.enabled` | 否 | 汇总表格 | 开启 Feign CircuitBreaker 集成 |

### 3.1 ProductClient 接口（20-30 行）

```java
@FeignClient(name = "product", fallback = ProductClient.ProductClientFallback.class)
public interface ProductClient {

    @GetMapping("/msg")
    String productMsg();

    @PostMapping("/product/listForOrder")
    List<ProductInfoOutput> listForOrder(@RequestBody List<String> productIdList);

    @PostMapping("/product/decreaseStock")
    void decreaseStock(@RequestBody List<DecreaseStockInput> decreaseStockInputList);
}
```

**要点**：

- **`fallback` 属性**：指定降级类 `ProductClientFallback`，Spring Cloud OpenFeign 3.0 的 `FeignCircuitBreakerTargeter` 会读取该属性并从 Spring 容器获取对应 Bean；
- **服务名 `product`**：Feign 通过 Eureka + LoadBalancer 解析 product 实例；
- **接口方法**：`productMsg()` 用于探测，`listForOrder()` 与 `decreaseStock()` 为订单业务使用。

### 3.2 ProductClientFallback（35-52 行）

```java
@Component
static class ProductClientFallback implements ProductClient {

    @Override
    public String productMsg() {
        return null;
    }

    @Override
    public List<ProductInfoOutput> listForOrder(List<String> productIdList) {
        return null;
    }

    @Override
    public void decreaseStock(List<DecreaseStockInput> decreaseStockInputList) {
        // 降级：不扣库存
    }
}
```

**要点**：

- **实现接口**：必须实现 `ProductClient` 的全部方法（含本项目的 `productMsg()`）；
- **`@Component`**：降级类需要以 Bean 形式存在于 Spring 容器，Feign 通过 `FeignContext` 按类型获取实例；
- **演示降级逻辑**：`listForOrder` 返回 `null`、`decreaseStock` 空实现（课程原样），仅用于验证降级被调用，并不是业务上合理的兜底。

### 3.3 OrderApplication `@ComponentScan`（10-13 行）

```java
@SpringBootApplication
@EnableFeignClients(basePackages = "com.imooc.product.client")
@EnableBinding(StreamClient.class)
@ComponentScan(basePackages = "com.imooc")
public class OrderApplication { ... }
```

**要点**：

- **为什么要扫描**：`ProductClientFallback` 位于 `com.imooc.product.client` 包，而 `OrderApplication` 默认只扫描 `com.imooc.order`；不扩大扫描范围会导致 Feign 找不到 fallback Bean（启动报 `No fallback instance of type ... found`）；
- **范围扩大影响**：扫描 `com.imooc` 会把 order 依赖模块（如 product-client）中的 `@Component` 一并注册，需注意 Bean 命名/依赖冲突。

### 3.4 配置项说明

| 配置 | 说明 |
|---|---|
| `feign.circuitbreaker.enabled: true`（order bootstrap.yml） | 开启 Feign 与 Spring Cloud CircuitBreaker 集成（替代课程 `feign.hystrix.enabled`） |
| `spring-cloud-starter-circuitbreaker-resilience4j` | 提供 `CircuitBreakerFactory` Bean（10-2 已引入 order） |
| `@ComponentScan(basePackages = "com.imooc")` | 注册 `ProductClientFallback` Bean |

**对象转换**：无手动转换；Feign 将 HTTP 响应通过 Decoder 反序列化为 `List<ProductInfoOutput>`；降级时直接返回 fallback 方法结果。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 声明式降级 | `@FeignClient(fallback = ...)` 把降级逻辑与远程调用绑定，业务代码无感知 |
| 降级类需注册为 Bean | 通过 `@Component` + 组件扫描（或 `@Bean`）让 Feign 从容器取得降级实例 |
| 与 CircuitBreaker 联动 | 开启 `feign.circuitbreaker.enabled` 后，超时/异常/熔断都会触发 fallback |
| 降级实现要合理 | 示例返回 null/空实现仅用于演示，真实业务需返回缓存/默认值 |

## 5. 已知问题 / 风险

- **降级返回 null 隐患**：`listForOrder` 返回 null 后，`OrderServiceImpl.create` 遍历 `productInfoList` 会抛 NPE，订单创建接口返回 500，并没有真正“优雅降级”。
- **扣库存空实现**：`decreaseStock` 降级为空操作，若订单创建流程继续执行，会出现“下单成功但未扣库存”的数据不一致。
- **无降级原因日志**：fallback 方法未打印异常信息，无法感知 product 故障与降级触发。
- **全局扫描范围过大**：`@ComponentScan(basePackages = "com.imooc")` 可能扫描到其它模块组件；更精确可只扫描 `com.imooc.product.client`。
- **降级类放在公共 client 模块**：若多个服务复用 `product-client`，各处都会带上 fallback，需确定是否所有调用方都需要相同降级策略。
- **Feign 默认超时与 CircuitBreaker 超时叠加**：Feign 配置的读超时与 TimeLimiter 超时共同决定失败时机，需要统一评估。

## 6. 建议改进方向

1. 降级 `listForOrder` 返回空列表或缓存数据，并在业务层做空集合判断，避免 NPE。
2. `decreaseStock` 降级时记录待补偿消息/告警，保证最终一致性。
3. fallback 中记录日志与异常原因（结合 Sleuth traceId）。
4. 将组件扫描范围缩小为 `com.imooc.product.client`，或通过 `@Bean` 显式注册 fallback。
5. 为 Feign 配置合理的连接/读取超时，并与 CircuitBreaker 超时协同，配合 10-7 指标监控验证。
