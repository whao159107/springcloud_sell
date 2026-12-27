# feign-hystrix 的使用

> 分支：`fuwu_10.6`
> 对应课程：第 10 章 服务容错 · 10-6 feign-hystrix的使用
> 相关文档：[ProductClient 与 Feign 降级分析](../doc/ProductClient_fallback分析.md) | [使用配置项](use-config-properties.md)

## 1. 本节目标

为 Feign 客户端 `ProductClient` 增加降级实现，order 服务通过 Feign 调用 product 失败时自动走 `ProductClientFallback`，而不是抛出异常。

## 2. 课程做法

1. `order/server/src/main/resources/bootstrap.yml` 开启 Feign 对 Hystrix 的支持：

```yaml
feign:
  hystrix:
    enabled: true
```

2. `ProductClient` 指定 `fallback` 并定义静态降级类：

```java
@FeignClient(name = "product", fallback = ProductClient.ProductClientFallback.class)
public interface ProductClient {

    @PostMapping("/product/listForOrder")
    List<ProductInfoOutput> listForOrder(@RequestBody List<String> productIdList);

    @PostMapping("/product/decreaseStock")
    void decreaseStock(@RequestBody List<DecreaseStockInput> decreaseStockInputList);

    @Component
    static class ProductClientFallback implements ProductClient {
        @Override
        public List<ProductInfoOutput> listForOrder(List<String> productIdList) {
            return null;
        }

        @Override
        public void decreaseStock(List<DecreaseStockInput> decreaseStockInputList) {
        }
    }
}
```

3. `OrderApplication` 增加 `@ComponentScan(basePackages = "com.imooc")`，让 `com.imooc.product.client` 包下的 `ProductClientFallback` Bean 被扫描注册。

## 3. 本项目适配（OpenFeign 3.0 + Spring Cloud CircuitBreaker）

Spring Cloud 2020.0.x 的 OpenFeign 移除了 Hystrix 集成，改为 Spring Cloud CircuitBreaker：

1. `order/server/src/main/resources/bootstrap.yml` 改为：

```yaml
feign:
  circuitbreaker:
    enabled: true
```

> 依赖：`order/server` 在 10-2 已引入 `spring-cloud-starter-circuitbreaker-resilience4j`，Feign 会使用其 `CircuitBreakerFactory`。
> 课程 `feign.hystrix.enabled: true` 对应本项目 `feign.circuitbreaker.enabled: true`。

2. `ProductClient` 保持 `@FeignClient(name = "product", fallback = ProductClient.ProductClientFallback.class)`，降级类实现接口全部方法（本项目接口还包含 `productMsg()`）：

```java
@FeignClient(name = "product", fallback = ProductClient.ProductClientFallback.class)
public interface ProductClient {

    @GetMapping("/msg")
    String productMsg();

    @PostMapping("/product/listForOrder")
    List<ProductInfoOutput> listForOrder(@RequestBody List<String> productIdList);

    @PostMapping("/product/decreaseStock")
    void decreaseStock(@RequestBody List<DecreaseStockInput> decreaseStockInputList);

    @Component
    static class ProductClientFallback implements ProductClient {
        @Override
        public String productMsg() { return null; }

        @Override
        public List<ProductInfoOutput> listForOrder(List<String> productIdList) { return null; }

        @Override
        public void decreaseStock(List<DecreaseStockInput> decreaseStockInputList) {
            // 降级：不扣库存
        }
    }
}
```

3. `OrderApplication` 增加 `@ComponentScan(basePackages = "com.imooc")`，使 `ProductClientFallback` 被注册为 Bean，供 Feign 降级时查找。

## 4. 测试

前置：Eureka、Config、order（8082）启动，product（8080）正常运行。

```bash
# 1. product 正常：Feign 调用成功
curl "http://localhost:8082/getProductMsg"
curl "http://localhost:8082/getProductList"

# 2. 停掉 product 服务后再次调用：Feign 走 ProductClientFallback
curl "http://localhost:8082/getProductMsg"        # 返回为空（fallback.productMsg() = null）
curl "http://localhost:8082/getProductList"       # 返回 ok（fallback.listForOrder() = null，日志 response=null）
curl "http://localhost:8082/productDecreaseStock" # 返回 ok（fallback.decreaseStock 空实现）
```

> 说明：order 服务还需要 `@ComponentScan(basePackages = "com.imooc")` 才能找到 `com.imooc.product.client.ProductClientFallback` 这个 `@Component`，否则启动时会提示找不到 fallback Bean。

## 5. 课程 Hystrix 与本项目 CircuitBreaker 对照

| 配置/代码 | 课程 Hystrix | 本项目 OpenFeign + Spring Cloud CircuitBreaker |
|---|---|---|
| 开启开关 | `feign.hystrix.enabled: true` | `feign.circuitbreaker.enabled: true` |
| 降级声明 | `@FeignClient(fallback = ...)` | `@FeignClient(fallback = ...)`（保持一致） |
| 降级实现 | 实现接口的静态内部类 | 同左，注意实现接口新增的 `productMsg()` |
| 降级依赖 | `spring-cloud-starter-netflix-hystrix` | `spring-cloud-starter-circuitbreaker-resilience4j`（10-2 已引入） |
| 扫描降级 Bean | `@ComponentScan(basePackages = "com.imooc")` | 同左 |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `product/client/src/main/java/com/imooc/product/client/ProductClient.java` | `@FeignClient` 增加 `fallback`，新增静态降级类 `ProductClientFallback` |
| `order/server/src/main/resources/bootstrap.yml` | 增加 `feign.circuitbreaker.enabled: true` |
| `order/server/src/main/java/com/imooc/order/OrderApplication.java` | 增加 `@ComponentScan(basePackages = "com.imooc")` |
