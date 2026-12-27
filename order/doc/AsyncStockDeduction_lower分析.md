# 异步扣库存分析（下）分析

> 所属模块：`order`（`OrderServiceImpl.create`）
> 功能：对现有下单同步扣库存代码逐行走查，分析改造为异步扣库存/Redis 方案的设计点与风险
> 对应视频：第 7 章 消息和异步 · 7-10 异步扣库存分析（下）（理论）
> 相关文档：[异步扣库存分析（下）](../docs/guide/async-stock-deduction-lower.md) | [OrderServiceImpl.create 函数分析](OrderServiceImpl_create分析.md)

---

## 1. 概述

- 函数定位：`HTTP POST /order/create` → `OrderController.create()` → `OrderServiceImpl.create(OrderDTO)`（`OrderServiceImpl.java`）→ 查商品 → 算价/详情入库 → 同步扣库存 → 订单主表入库
- 视频定位：7-10 接续 7-9 的方案，在现有 `OrderServiceImpl.create()` 上标注改造点，讨论用 Redis 缓存库存 + MQ 异步扣库存的落地思路及数据一致性问题。
- 核心区别：

| 方案 | 扣库存方式 | Redis 角色 | 数据一致性 |
|---|---|---|---|
| 现状：同步 Feign | `productClient.decreaseStock()` 直接调用 | 无（7-7/7-8 已缓存但下单未使用） | 跨服务事务无法回滚 |
| 视频改造思路 | 订单入库后发消息，product 异步扣 DB | 先读 Redis 预校验/预扣，失败回滚 | 最终一致 + 补偿 |
| 本分支代码 | 仍为现状同步 Feign | `product_stock_*` 仅由 product 消息刷新 | — |

- 调用链（现状）：

```text
OrderController.create()
  → OrderServiceImpl.create()
      ├── productClient.listForOrder(productIdList)
      ├── orderDetailRepository.save(orderDetail) × N
      ├── productClient.decreaseStock(decreaseStockInputList)
      └── orderMasterRepository.save(orderMaster)
```

- 命令示例：本节为理论分析，无新增命令；验证接口见 [下单流程 API](../docs/order-api.md)。
- 限制条件：改造需引入可靠消息投递与补偿机制；Redis 预扣需原子操作；订单与库存最终一致需业务接受。

## 2. 主流程图

### 2.1 OrderServiceImpl.create 现状与改造点

![OrderServiceImpl.create 现状与改造点](pic/AsyncStockDeduction_lower.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `OrderServiceImpl.create(OrderDTO)` | 是 | 展开分析（现状） | 7-10 走查对象，标注改造点 |
| `productClient.listForOrder()` | 否 | 汇总表格 | 同步查询商品，保留 |
| `productClient.decreaseStock()` | 是 | 展开分析（待改造） | 同步扣库存调用，计划改为 MQ 异步 |
| `OrderMasterRepository.save()` | 否 | 汇总表格 | 订单主表入库 |
| Redis 预扣与补偿方案 | 是 | 展开分析（设计） | 视频提出的改造思路 |

### 3.1 OrderServiceImpl.create（现状）

```java
String orderId = KeyUtil.genUniqueKey();
//查询商品信息(调用商品服务)
List<String> productIdList = orderDTO.getOrderDetailList().stream()
        .map(OrderDetail::getProductId).collect(Collectors.toList());
List<ProductInfoOutput> productInfoList = productClient.listForOrder(productIdList);

//计算总价 + 订单详情入库
for (OrderDetail orderDetail : orderDTO.getOrderDetailList()) { ... }

//扣库存(调用商品服务)
List<DecreaseStockInput> decreaseStockInputList = orderDTO.getOrderDetailList().stream()
        .map(e -> new DecreaseStockInput(e.getProductId(), e.getProductQuantity()))
        .collect(Collectors.toList());
productClient.decreaseStock(decreaseStockInputList);

//订单入库
orderMasterRepository.save(orderMaster);
return orderDTO;
```

**要点**：

- **同步扣库存位置**：位于订单详情入库之后、订单主表入库之前；`productClient.decreaseStock` 抛异常时下单失败，但已保存的订单详情依赖事务回滚。
- **视频改造点 1（Redis）**：在 `//扣库存` 处先用 Redis 校验/扣减缓存库存，若订单入库异常则回滚 Redis。
- **视频改造点 2（MQ）**：将 `//扣库存` 从同步调用改为发送消息，由商品服务消费扣减数据库库存（异步扣库存）。
- **改造后顺序建议**：订单入库 → 发送消息（事务后）→ 返回；扣库存结果通过消息/失败事件回传。
- **改造后需处理**：`orderId` 生成与传递、消息幂等键、失败回滚/补偿。

### 3.2 productClient.decreaseStock（待改造）

```java
@PostMapping("/product/decreaseStock")
void decreaseStock(@RequestBody List<DecreaseStockInput> decreaseStockInputList);
```

**要点**：

- 现有 Feign 同步接口由 product `ProductController.decreaseStock` 提供，内部完成扣库存 + 发 `productInfo` 消息（7-8）。
- 改造后该接口不再由下单主流程同步调用，而是由 MQ 消费者调用/复用 Service 逻辑。
- 若保留接口供其他场景使用，需注意同步扣库存与异步扣库存并存时的事务/幂等问题。

### 3.3 Redis 预扣与一致性设计（视频思路）

**要点**：

- **Redis 预扣**：下单前对每个商品执行 Lua 脚本（校验 `product_stock_<id> >= quantity` 后 `DECRBY`），原子操作避免并发超卖。
- **失败回滚**：订单入库失败或发送消息失败时，使用 `INCRBY` 回补 Redis 预扣量。
- **DB 最终扣减**：product 消费订单消息后在事务内扣减数据库库存，通过 `productInfo` 消息刷新 Redis 为 DB 真实库存（覆盖预扣值）。
- **幂等**：按 orderId 建立去重表/唯一索引，重复消息直接 ack 跳过。
- **补偿**：定时任务对账 Redis 与 DB 库存，处理异常中断（如服务重启）遗留的预扣。

### 辅助组件

| 组件 / 服务 | 说明 |
|---|---|
| `KeyUtil.genUniqueKey()` | 生成订单号/详情 ID |
| `OrderDetailRepository` / `OrderMasterRepository` | 订单详情与主表仓储 |
| MQ（计划） | 订单创建消息队列，待新增 |
| Redis `product_stock_<id>` | 7-7/7-8 已写入，7-10 规划用于下单预扣 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 保留同步查询、异步扣库存 | 商品信息用于算价必须同步，扣库存可异步 |
| Redis 预扣降低超卖风险 | 下单入口用原子脚本快速校验/预扣 |
| DB 为准 + 消息刷新缓存 | 最终以数据库扣减结果修正 Redis |
| 需要补偿与幂等 | 跨服务/跨存储一致性必须配套对账与去重 |

## 5. 已知问题 / 风险

- **当前未改造**：本分支为理论视频，`OrderServiceImpl.create()` 仍同步扣库存；文档中的方案尚未落地。
- **Redis 与 DB 双写一致性**：预扣 Redis、异步扣 DB、消息刷新缓存，中间失败会不一致，需对账补偿。
- **消息可靠性**：订单入库后消息丢失会漏扣库存；需本地消息表/发送确认。
- **幂等缺失**：若无订单号幂等键，消息重试会重复扣库存。
- **分布式事务复杂度**：引入 MQ/Redis 后链路变长，排查与测试成本上升。
- **视频方案未给出完整实现**：7-9/7-10 只做了设计和代码走查，具体消费者、失败事件、补偿任务需要后续自行设计。

## 6. 建议改进方向

1. 定义订单创建消息体与主题，order 订单事务提交后可靠发送（本地消息表 + 定时补偿）。
2. product 新增订单消息消费者，复用 `decreaseStockProcess` 逻辑并加订单号幂等去重；失败发送失败事件。
3. order 消费失败事件，更新订单状态为取消并触发 Redis 预扣回补。
4. Redis 预扣使用 Lua 脚本保证原子性；设置预扣超时时间，定时对账清理过期预扣。
5. 增加库存对账任务（DB 库存 vs Redis 缓存）和监控告警，异常自动修复或人工介入。
6. 补充集成测试覆盖：并发下单、消息重试、扣库存失败、服务重启补偿等场景。
