# 异步扣库存分析（下）

> 分支：`yibuxiaoxi_7.10`
> 对应课程：第 7 章 消息和异步 · 7-10 异步扣库存分析（下）（理论，无代码改动）
> 相关文档：[异步扣库存分析（上）](async-stock-deduction-upper.md) | [异步扣库存（下）分析](../doc/AsyncStockDeduction_lower分析.md)

## 1. 代码走查：OrderServiceImpl.create

视频 7-10 逐行查看 `OrderServiceImpl.create()`，标注改造位置：

```java
// 查询商品信息(调用商品服务)
List<ProductInfoOutput> productInfoList = productClient.listForOrder(productIdList);

// 计算总价
BigDecimal orderAmount = new BigDecimal(BigInteger.ZERO);
for (OrderDetail orderDetail : orderDTO.getOrderDetailList()) { ... }

// 扣库存(调用商品服务)   ← 同步调用，改造为异步扣库存
List<DecreaseStockInput> decreaseStockInputList = ...
productClient.decreaseStock(decreaseStockInputList);

// 订单入库
orderMasterRepository.save(orderMaster);
```

## 2. 改造思路

1. **保留同步**：查询商品信息（需要商品价格/名称生成订单明细与快照）、订单详情与主表入库；
2. **改为异步**：去掉同步 `productClient.decreaseStock(...)`，订单入库成功后发送订单创建消息到 MQ，由商品服务消费并扣减数据库库存；
3. **Redis 库存方案**（视频分析）：
   - 下单时先读取 Redis `product_stock_<productId>` 做库存预校验/预扣；
   - 订单入库失败或消息发送失败时回滚 Redis 预扣；
   - 商品服务消费订单消息后扣减数据库库存，并通过 `productInfo` 消息刷新 Redis 库存；
4. **数据一致性**：订单库事务与 MQ/Redis 之间采用最终一致性，需要幂等、重试、补偿与对账；
   视频同时讨论了本地事务、分布式事务以及 Dubbo + Zookeeper 与 Spring Cloud 方案的对比。

## 3. 与当前代码的差距

- 已完成（7-6 ~ 7-8）：product 扣库存后发 `productInfo` 消息，order 消费写入 Redis `product_stock_<productId>`；
- 未完成：
  - `OrderServiceImpl.create()` 仍同步调用 `productClient.decreaseStock`；
  - 未实现“订单入库 → 发订单消息 → product 异步扣库存”消费者；
  - 未实现 Redis 原子预扣、失败回滚、幂等去重与补偿任务。

## 4. 后续落地建议

1. 新增订单创建消息 DTO（orderId、商品明细），在订单事务提交后发送（本地消息表/事务同步）；
2. product 新增订单消息消费者，按 orderId 幂等扣减数据库库存，失败发送失败事件；
3. order 消费失败事件取消订单或标记异常；
4. 使用 Redis Lua 脚本原子预扣库存，定时对账修复 Redis 与 DB 差异；
5. 全链路增加消息 ID、日志与监控指标。
