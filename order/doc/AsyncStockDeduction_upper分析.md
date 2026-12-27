# 异步扣库存分析（上）分析

> 所属模块：`order`（`OrderServiceImpl.create` 现有流程）
> 功能：对比同步扣库存与异步扣库存方案，分析引入 MQ 后的流程变化与可靠性问题
> 对应视频：第 7 章 消息和异步 · 7-9 异步扣库存分析（上）（理论）
> 相关文档：[异步扣库存分析（上）](../docs/guide/async-stock-deduction-upper.md) | [OrderServiceImpl.create 函数分析](OrderServiceImpl_create分析.md)

---

## 1. 概述

- 现有同步流程：`OrderController.create()` → `OrderServiceImpl.create()` → `productClient.listForOrder()`（查商品）→ 订单详情入库 → `productClient.decreaseStock()`（同步扣库存）→ `OrderMasterRepository.save()`（订单入库）
- 视频定位：7-9 从架构角度分析同步扣库存的问题，提出“订单入库 → 发消息 → 商品服务异步扣库存”的方案；7-10 再走查代码确定改造点。
- 核心区别：

| 维度 | 同步扣库存（现状） | 异步扣库存（目标方案） |
|---|---|---|
| 调用方式 | order 同步 Feign 调用 product | order 发 MQ 消息，product 消费后扣库存 |
| 响应时间 | 叠加查商品 + 扣库存耗时 | 只叠加查商品耗时，扣库存异步 |
| 可用性 | product 不可用则下单失败 | product 短暂不可用时消息在队列排队 |
| 一致性 | 跨服务无法本地事务回滚 | 最终一致，需幂等/重试/补偿 |
| 复杂度 | 低 | 高（可靠投递、幂等、对账） |

- 调用链（目标）：

```text
order.create()
  → productClient.listForOrder()（同步查询，生成订单详情）
  → order 主表/详情入库
  → 发送订单创建消息到 MQ
  → 返回下单成功
product 消费订单消息
  → 扣减数据库库存
  → 发送 productInfo 库存变更消息（7-6~7-8 已实现）
order 消费 productInfo
  → 更新 Redis product_stock_<productId>
```

- 命令示例：本节为理论分析，无新增命令；相关验证见 7-6~7-8 文档。
- 限制条件：异步方案要求业务可接受短暂库存不一致与延迟；需要消息队列高可用与监控。

## 2. 主流程图

### 2.1 同步扣库存 vs 异步扣库存流程

![同步扣库存 vs 异步扣库存流程](pic/AsyncStockDeduction_upper.svg)

## 3. 主要函数/流程分析

### 主要分析项清单

| 项 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `OrderServiceImpl.create()` 同步流程 | 是 | 展开分析（现状） | 对照异步改造的基准 |
| 异步扣库存消息链路 | 是 | 展开分析（目标） | 7-9 核心方案 |
| `productClient.decreaseStock()` | 是 | 展开（跨模块说明） | 将被异步消息替代的调用 |
| `ProductInfoReceiver` 库存消息 | 是 | 展开（7-6~7-8 已实现） | 已具备库存变化通知基础 |

### 3.1 OrderServiceImpl.create 现状（同步扣库存）

```java
// 查询商品信息(调用商品服务)
List<ProductInfoOutput> productInfoList = productClient.listForOrder(productIdList);
// 计算总价 + 订单详情入库
...
// 扣库存(调用商品服务)
productClient.decreaseStock(decreaseStockInputList);
// 订单入库
orderMasterRepository.save(orderMaster);
```

**要点**：

- 扣库存位于订单主表入库之前，同步阻塞；第 3 步失败会抛异常导致下单失败。
- 订单详情已入库而订单主表未入库时，需要依赖事务回滚；若后续改造中扣库存移出事务，需重新设计失败补偿。
- 查商品信息仍建议保留同步，因为需要价格/名称计算订单金额与生成快照（也可考虑缓存）。

### 3.2 异步扣库存消息链路（目标）

```text
order 下单成功 → MQ(Order Created) → product 消费 → 扣 DB 库存 → 发 productInfo → order 更新 Redis
```

**要点**：

- **生产者**：order 在订单主表/详情入库成功后发送订单消息；消息需携带 orderId、商品明细。
- **消费者**：product 根据订单明细扣库存，按订单号幂等（唯一索引/去重表）。
- **失败补偿**：product 扣库存失败（库存不足/商品不存在）应发送失败消息或写失败表，order 据此取消订单/退款。
- **库存预校验**：下单前可读取 Redis 库存做快速校验，但最终以数据库/幂等扣减为准，防止超卖。

### 3.3 与 7-6~7-8 已实现部分的衔接

- 7-6~7-8 已完成 product 扣库存之后发 `productInfo` 消息、order 消费并写 Redis 的链路（`ProductInfoReceiver`）。
- 7-9 的方案是在下单入口改用 MQ 异步触发扣库存，再利用现有 `productInfo` 链路刷新 order 的库存缓存。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 核心步骤同步、非核心异步 | 查询商品生成订单快照同步，扣库存异步 |
| 消息携带完整业务键 | orderId + 商品明细，便于幂等与追踪 |
| 幂等与补偿 | 消费按订单号幂等，失败通过消息/失败表补偿 |
| 可观测性 | 需跟踪消息从下单到扣库存的全链路状态 |

## 5. 已知问题 / 风险

- **数据一致性**：订单与库存松开事务后，只能最终一致，可能出现短暂超卖或订单扣库存延迟。
- **消息丢失**：订单入库后消息发送失败会漏扣库存，需要可靠投递（本地消息表/发送确认）。
- **重复消费**：MQ 重试可能导致重复扣库存，需要幂等键。
- **失败处理缺失**：当前代码未设计扣库存失败后的订单取消/回补流程。
- **用户感知**：下单接口立即返回成功，但库存实际扣减可能延迟，前端需提示处理中或异步查询状态。

## 6. 建议改进方向

1. 定义订单创建消息 DTO（orderId、buyer、商品明细）并约定幂等键。
2. 在 order 订单入库事务中写本地消息表，事务提交后可靠投递 MQ，定时任务补偿未发送消息。
3. product 消费消息使用唯一约束/去重表保证每个 orderId 只扣一次库存。
4. 扣库存失败发送失败事件，order 消费后更新订单状态为取消/失败并记录原因。
5. 结合 Redis 库存做下单预校验，最终扣减以数据库为准，定期对账修复差异。
