# ProductInfoReceiver.process（Redis 缓存）分析

> 所属类：`com.imooc.order.message.ProductInfoReceiver`
> 功能：消费 `productInfo` 队列消息，解析为 `ProductInfoOutput` 并写入 Redis `product_stock_<productId>`
> 对应视频：第 7 章 消息和异步 · 7-7 商品和订单服务中使用 MQ（中）
> 相关文档：[使用 Redis 缓存库存](../docs/guide/redis-stock-cache.md)

---

## 1. 概述

- 函数定位：product `ProductServiceImpl.decreaseStock()` → `AmqpTemplate.convertAndSend("productInfo", JsonUtil.toJson(ProductInfoOutput))` → RabbitMQ `productInfo` 队列 → order `ProductInfoReceiver.process(String)`（`ProductInfoReceiver.java:27-34`）→ `JsonUtil.fromJson(..., ProductInfoOutput.class)` → `StringRedisTemplate.opsForValue().set("product_stock_<id>", stock)`
- 入口信息：
  - 类路径：`com.imooc.order.message.ProductInfoReceiver`（`@Slf4j`、`@Component`）
  - 监听：`@RabbitListener(queuesToDeclare = @Queue("productInfo"))`
  - 依赖：`StringRedisTemplate`（`spring-boot-starter-data-redis` 自动配置）
  - 配置：`bootstrap.yml` / `config-repo/order-dev.yml` 的 `spring.redis.host/port`
- 核心区别：

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 直接查询商品服务获取库存 | order 调 Feign `/product/listForOrder` | 数据实时 | 强耦合，增加商品服务压力 |
| 消费 MQ 更新 Redis（本项目） | product 发消息，order 消费写入 `product_stock_*` | 异步解耦，下单可快速读缓存 | 存在延迟与一致性窗口；消息乱序会覆盖 |
| Redis 字符串覆盖（本节） | `SET product_stock_<id> <stock>` | 简单直观 | 非原子扣减，乱序/重复覆盖风险 |

- 调用链：`ProductInfoReceiver.process(String)` → `JsonUtil.fromJson(message, ProductInfoOutput.class)` → `log.info` → `for`/单条 `stringRedisTemplate.opsForValue().set(...)`
- 命令示例：

```bash
# 查看缓存
redis-cli GET product_stock_157875196366160022
```

- 限制条件：需 RabbitMQ、Redis 运行；消息 JSON 结构必须与 `ProductInfoOutput` 一致；本分支消息体是单个对象，7-8 改为列表。

## 2. 主流程图

### 2.1 ProductInfoReceiver Redis 写入流程

![ProductInfoReceiver Redis 写入流程](pic/ProductInfoReceiver_redis.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `ProductInfoReceiver.process(String)` | 是 | 展开分析 | 监听入口，解析并写 Redis |
| `JsonUtil.fromJson(String, Class)` | 是 | 展开（跨模块） | JSON → ProductInfoOutput |
| `StringRedisTemplate.opsForValue().set` | 否 | 汇总表格 | Redis 写入操作 |

### 3.1 ProductInfoReceiver.process（27-34）

```java
@RabbitListener(queuesToDeclare = @Queue("productInfo"))
public void process(String message) {
    //message => ProductInfoOutput
    ProductInfoOutput productInfoOutput = (ProductInfoOutput) JsonUtil.fromJson(message, ProductInfoOutput.class);
    log.info("从队列【{}】接收到消息：{}", "productInfo", productInfoOutput);

    //存储到redis中
    stringRedisTemplate.opsForValue().set(
            String.format(PRODUCT_STOCK_TEMPLATE, productInfoOutput.getProductId()),
            String.valueOf(productInfoOutput.getProductStock()));
}
```

**要点**：

- **对象反序列化**：`JsonUtil.fromJson(message, ProductInfoOutput.class)` 把 JSON 转为对象；异常时返回 null，后续 `getProductId()` 会 NPE。
- **Key 约定**：`PRODUCT_STOCK_TEMPLATE = "product_stock_%s"`（第 22 行左右），按商品 ID 存储剩余库存。
- **Value 类型**：库存数字转字符串存入 String 结构。
- **无到期时间**：key 永久保留，商品下架或长期未变会持续占用空间。
- **无异常处理**：Redis 连接失败异常抛给监听容器，消息默认重新入队可能造成反复重试。

### 3.2 JsonUtil.fromJson（跨模块）

```java
public static Object fromJson(String string, Class classType) {
    try {
        return objectMapper.readValue(string, classType);
    } catch (IOException e) {
        e.printStackTrace();
    }
    return null;
}
```

**要点**：

- 位于 `product-common`，order 通过依赖 `product-common` 使用。
- 吞异常返回 null，是消费端空指针的根因之一。

### 辅助组件

| 组件 | 说明 |
|---|---|
| `StringRedisTemplate` | Spring Data Redis 字符串模板，自动配置连接 `localhost:6379` |
| `@Queue("productInfo")` | 声明队列，与 product 发送的队列名一致 |
| `ProductInfoOutput` | 消息反序列化目标类 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| MQ 驱动缓存刷新 | 商品库存变化通过消息异步同步到 order 的 Redis |
| Key 命名统一 | `product_stock_<productId>` 便于订单服务按商品 ID 读取 |
| 数据解耦 | order 不直接访问商品库，仅消费消息 |
| 为异步扣库存铺路 | 7-9/7-10 将基于 Redis 库存进行下单预校验/预扣 |

## 5. 已知问题 / 风险

- **乱序覆盖**：多商品/多用例并发扣减时消息顺序不保证，旧库存可能覆盖新库存。
- **解析失败 NPE**：`JsonUtil` 返回 null，`process` 未判空。
- **整值覆盖而非原子扣减**：后续若在 Redis 直接扣库存需用 Lua/原子操作，避免超卖。
- **消息重试风险**：Redis 异常时消费失败消息可能被重复投递，覆盖写虽然幂等但有延迟。
- **无过期/清理策略**：`product_stock_*` 长期累积，缺少过期或删除机制。

## 6. 建议改进方向

1. 消息增加版本号/时间戳，Redis 写入前比较版本，避免乱序覆盖旧值。
2. `process` 增加判空与异常处理，解析失败记录日志并将消息转入死信队列。
3. 为库存 key 设置合理 TTL 或在商品下架时清理。
4. 使用 Redis Lua 脚本实现原子预扣/回补，配合订单消息实现异步扣库存。
5. 使用 Hash 结构按商品聚合同一命名空间，便于批量查询与监控。
