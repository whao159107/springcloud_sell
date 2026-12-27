# OrderServiceImpl.finish 函数分析

> 所属类：`com.imooc.order.service.impl.OrderServiceImpl`
> 功能：完结订单——校验订单存在且为新订单，修改为完结状态并返回订单主表与详情
> 对应视频：第 9 章 Zuul 综合使用 · 9-6 完结订单接口开发
> 相关文档：[完结订单接口开发](../docs/guide/finish-order.md)

---

## 1. 概述

- 函数定位：HTTP 入口 `POST /order/finish`，按分层调用链：

```text
POST /order/finish?orderId=xxx
  → OrderController.finish(orderId)
  → OrderService.finish(orderId)（接口）
  → OrderServiceImpl.finish(orderId)（@Service）
      → OrderMasterRepository.findById(orderId)（JPA 派生：where id = ?）
      → OrderStatusEnum 校验状态 == NEW(0)
      → orderMaster.setOrderStatus(FINISHED=1) + OrderMasterRepository.save()
      → OrderDetailRepository.findByOrderId(orderId)（where order_id = ?）
      → BeanUtils.copyProperties(orderMaster, orderDTO)
  → ResultVOUtil.success(OrderDTO)
```

- 核心区别（创建订单 vs 完结订单）：

| 维度 | `create`（ch4 已实现） | `finish`（本节新增） |
|---|---|---|
| 入口 | `POST /order/create` | `POST /order/finish` |
| 起始校验 | 参数校验、购物车非空 | 订单存在、状态必须为 NEW |
| 远程调用 | 调用 product 查商品/扣库存 | 不调用远程服务 |
| 状态变更 | 插入订单主表 + 详情 | 更新订单状态为 FINISHED |
| 返回 | `orderId` | 完整 `OrderDTO`（含详情列表） |

- 命令示例：

```bash
curl -X POST "http://localhost:8082/order/finish?orderId=<orderId>"
```

- 限制条件：只能完结状态为 `NEW(0)` 的订单；重复完结返回 `ORDER_STATUS_ERROR(4)`；订单不存在返回 `ORDER_NOT_EXIST(3)`。

## 2. 主流程图

### 2.1 分层调用图

![OrderServiceImpl.finish 分层调用图](pic/OrderServiceImpl_finish_layered.svg)

### 2.2 finish 判定流程

![OrderServiceImpl.finish 判定流程](pic/OrderServiceImpl_finish_flow.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `OrderController.finish()` | 是 | 展开分析 | HTTP 入口，调用 Service 并包装响应 |
| `OrderServiceImpl.finish()` | 是 | 展开分析 | 核心业务：查订单、判状态、更新、查详情、组装 DTO |
| `OrderDetailRepository.findByOrderId()` | 是 | 展开分析 | JPA 派生查询，对应 SQL 条件 |
| `OrderService.finish()` | 否 | 汇总表格 | 接口声明 |
| `OrderMasterRepository.findById()` | 否 | 汇总表格 | JpaRepository 标准方法 |
| `ResultVOUtil.success()` | 否 | 汇总表格 | 统一响应包装 |

### 3.1 OrderController.finish（68-71 行）

```java
@PostMapping("/finish")
public ResultVO<OrderDTO> finish(@RequestParam("orderId") String orderId) {
    return ResultVOUtil.success(orderService.finish(orderId));
}
```

**要点**：

- **请求方式**：`POST /order/finish`，`orderId` 用 `@RequestParam` 接收；
- **薄 Controller**：不包含业务逻辑，直接委托给 `OrderService.finish` 并用 `ResultVOUtil.success` 包装；
- **异常处理**：`OrderException` 由全局异常处理（本模块已有异常处理机制）转为统一错误响应。

### 3.2 OrderServiceImpl.finish（93-121 行）

```java
@Override
public OrderDTO finish(String orderId) {
    // 1. 先查询订单
    Optional<OrderMaster> orderMasterOptional = orderMasterRepository.findById(orderId);
    if (!orderMasterOptional.isPresent()) {
        throw new OrderException(ResultEnum.ORDER_NOT_EXIST);
    }

    // 2. 判断订单状态
    OrderMaster orderMaster = orderMasterOptional.get();
    if (!OrderStatusEnum.NEW.getCode().equals(orderMaster.getOrderStatus())) {
        throw new OrderException(ResultEnum.ORDER_STATUS_ERROR);
    }

    // 3. 修改订单状态为完结
    orderMaster.setOrderStatus(OrderStatusEnum.FINISHED.getCode());
    orderMasterRepository.save(orderMaster);

    // 4. 查询订单详情
    List<OrderDetail> orderDetailList = orderDetailRepository.findByOrderId(orderId);
    if (CollectionUtils.isEmpty(orderDetailList)) {
        throw new OrderException(ResultEnum.ORDER_NOT_EXIST);
    }

    OrderDTO orderDTO = new OrderDTO();
    BeanUtils.copyProperties(orderMaster, orderDTO);
    orderDTO.setOrderDetailList(orderDetailList);
    return orderDTO;
}
```

**要点**：

- **步骤 1 查订单**：`orderMasterRepository.findById(orderId)` 返回 `Optional<OrderMaster>`，不存在抛 `ORDER_NOT_EXIST(code=3)`；
- **步骤 2 状态校验**：仅允许 `OrderStatusEnum.NEW(0)` 的订单完结，否则抛 `ORDER_STATUS_ERROR(code=4)`，防止重复完结/已取消订单被完结；
- **步骤 3 状态流转**：把 `orderStatus` 更新为 `OrderStatusEnum.FINISHED(1)` 并 `save` 落库；
- **步骤 4 查详情并判空**：`orderDetailRepository.findByOrderId(orderId)` 返回详情列表，为空视为订单数据异常抛 `ORDER_NOT_EXIST`；
- **DTO 组装**：`BeanUtils.copyProperties(orderMaster, orderDTO)` 拷贝同名字段（orderId、buyerName、buyerPhone、buyerAddress、buyerOpenid、orderAmount、orderStatus、payStatus），再设置 `orderDetailList`；
- **未更新 updateTime**：本节未设置 `updateTime`（与 create 不同），可在改进中补充。

#### 流程图

![OrderServiceImpl.finish 判定流程](pic/OrderServiceImpl_finish_flow.svg)

### 3.3 OrderDetailRepository.findByOrderId（14-17 行）

```java
List<OrderDetail> findByOrderId(String orderId);
```

**要点**：

- **Spring Data JPA 方法名派生查询**：`findByOrderId` → `where order_id = ?`，返回 `List<OrderDetail>`；
- **对应实体**：`OrderDetail` 的 `orderId` 字段为外键关联订单主表 id。

### 辅助说明

| 函数/类 | 说明 |
|---|---|
| `OrderService.finish(String)` | 接口声明，Controller 依赖接口而非实现 |
| `OrderMasterRepository.findById(String)` | JpaRepository 标准方法，返回 `Optional<OrderMaster>` |
| `OrderStatusEnum` | NEW(0, "新订单")、FINISHED(1, "完结")、CANCEL(2, "取消") |
| `ResultEnum` | 新增 ORDER_NOT_EXIST(3, "订单不存在")、ORDER_STATUS_ERROR(4, "订单状态错误") |
| `ResultVOUtil.success(object)` | 包装 `{"code":0,"msg":"成功","data":orderDTO}` |

**对象转换**：`OrderMaster` + `List<OrderDetail>` → `OrderDTO`，使用 `BeanUtils.copyProperties` 拷贝同名字段，再单独设置 `orderDetailList`；详情字段原样返回，不做额外转换。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 状态机约束 | 只有 NEW 可以流转到 FINISHED，重复操作被 ORDER_STATUS_ERROR 拦截 |
| 校验前置 | 查不到订单、详情为空均抛 OrderException，由统一异常处理返回错误 |
| 分层调用 | Controller 薄，Service 承载业务，Repository 负责数据访问 |
| 返回完整订单信息 | 返回 OrderDTO（主表字段 + 详情列表），便于卖家端展示 |
| 卖家权限由网关控制 | 本节接口本身不做角色校验，9-7/9-8 在网关 `/order/finish` 鉴权 |

## 5. 已知问题 / 风险

- **无幂等设计**：重复调用返回状态错误，但若并发同时调用 finish，两个请求都读到 NEW 可能都执行 save（需乐观锁或状态条件更新）。
- **未更新 updateTime**：完结后 `updateTime` 仍为创建时间，审计不准确。
- **未校验订单所属卖家**：目前任意卖家可完结任意订单，真实业务需校验订单归属商户。
- **订单详情为空时复用 ORDER_NOT_EXIST**：语义不够精确，可新增 `ORDER_DETAIL_NOT_EXIST` 错误码。
- **直接返回实体列表**：`OrderDTO` 中包含 `OrderDetail` 持久化实体字段，若字段敏感/结构变化会影响接口兼容性，可改用 VO。
- **接口无鉴权**：直接访问 order 服务可绕过网关，生产需内网隔离或服务间鉴权。

## 6. 建议改进方向

1. 增加 `@Transactional` 与乐观锁（version）或条件更新，保证并发完结的一致性。
2. 完结时更新 `updateTime`，并记录状态变更日志。
3. 校验订单归属（卖家 id）后再允许完结。
4. 区分 `ORDER_DETAIL_NOT_EXIST` 等更精确的错误码；返回专用 VO 而非实体。
5. 与网关 9-7/9-8 的卖家鉴权配合，并限制 order 服务仅内网/网关可访问。
