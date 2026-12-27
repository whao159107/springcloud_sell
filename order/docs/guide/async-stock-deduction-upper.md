# 异步扣库存分析（上）

> 分支：`yibuxiaoxi_7.9`
> 对应课程：第 7 章 消息和异步 · 7-9 异步扣库存分析（上）（理论，无代码改动）
> 相关文档：[异步扣库存（上）分析](../doc/AsyncStockDeduction_upper分析.md) | [异步扣库存分析（下）](async-stock-deduction-lower.md)

## 1. 当前下单流程（同步扣库存）

`OrderServiceImpl.create()` 现有流程：

1. 调用商品服务 `productClient.listForOrder(productIdList)` 查询商品信息；
2. 计算总价，生成订单详情并入库（`OrderDetailRepository.save`）；
3. 调用商品服务 `productClient.decreaseStock(decreaseStockInputList)` 同步扣库存；
4. 订单主表入库（`OrderMasterRepository.save`）。

同步方案的问题：

- 订单服务强依赖商品服务可用性，商品服务超时/宕机会导致下单失败；
- 扣库存耗时叠加到下单接口响应时间；
- 第 3 步成功、第 4 步失败时库存已扣但订单未入库，事务跨服务无法回滚。

## 2. 异步扣库存方案

```text
订单服务                               RabbitMQ                         商品服务
   │ 1. 查询商品、算价、订单入库           │                                  │
   │ 2. 发送 Order Created 消息 ────────> │ ───────────────────────────────> │ 3. 消费消息，扣减数据库库存
   │ 4. 立即返回下单结果                    │                                  │ 4. 扣减后发 productInfo 消息
```

- 订单服务下单主流程不再同步调用 `productClient.decreaseStock`；
- 订单入库成功后发送消息，商品服务异步消费扣减库存；
- 消息传递库存变化（已由 7-6 ~ 7-8 的 product → order `productInfo` 消息实现，order 将库存写入 Redis `product_stock_<productId>`）；
- 方案带来的问题：
  - **可靠性**：订单入库成功但消息发送失败会漏扣库存；
  - **幂等**：消息重复投递会重复扣库存；
  - **最终一致性**：扣库存失败需回退订单或补偿；
  - **超卖控制**：下单时需快速校验库存，可结合 Redis 库存缓存预扣。

## 3. 本分支状态

- 理论视频，无代码改动；代码基线同 `yibuxiaoxi_7.8`；
- `OrderServiceImpl.create()` 仍保持同步 Feign 扣库存，后续 7-10 进一步分析代码改造点。
