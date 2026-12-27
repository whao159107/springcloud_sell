# 完结订单接口开发

> 分支：`zuul_9.6`
> 对应课程：第 9 章 Zuul 综合使用 · 9-6 完结订单接口开发
> 相关文档：[OrderServiceImpl.finish 函数分析](../doc/OrderServiceImpl_finish分析.md) | [模拟买家卖家登录功能实现（下）](../../../user/docs/guide/buyer-seller-login-lower.md)

## 1. 本节目标

为 order 服务新增「完结订单」接口：卖家把状态为「新订单（NEW）」的订单改为「完结（FINISHED）」，并返回订单主表 + 订单详情。

## 2. 实现步骤

### 2.1 ResultEnum 增加结果码

```java
ORDER_NOT_EXIST(3, "订单不存在"),
ORDER_STATUS_ERROR(4, "订单状态错误")
```

### 2.2 OrderService 增加方法

```java
OrderDTO finish(String orderId);
```

### 2.3 OrderDetailRepository 增加派生查询

```java
List<OrderDetail> findByOrderId(String orderId);
// 等价 SQL：select ... from order_detail where order_id = ?
```

### 2.4 OrderServiceImpl.finish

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

### 2.5 OrderController.finish

```java
@PostMapping("/finish")
public ResultVO<OrderDTO> finish(@RequestParam("orderId") String orderId) {
    return ResultVOUtil.success(orderService.finish(orderId));
}
```

> 课程中接口为 `POST /order/finish`，本项目保持同一路径与请求方式，参数 `orderId` 通过查询参数/表单传递。

## 3. 测试

前置：Eureka、Config、product、order（8082）、MySQL 已启动，且存在一笔「新订单」状态的订单（可通过下单接口 `POST /order/create` 或数据库准备）。

```bash
# 1. 完结订单（成功）
curl -X POST "http://localhost:8082/order/finish?orderId=<订单ID>"

# 2. 再次完结同一订单：订单状态错误 code=4
curl -X POST "http://localhost:8082/order/finish?orderId=<订单ID>"

# 3. 不存在的订单：订单不存在 code=3
curl -X POST "http://localhost:8082/order/finish?orderId=not_exist"
```

返回示例（成功）：

```json
{
  "code": 0,
  "msg": "成功",
  "data": {
    "orderId": "...",
    "buyerName": "...",
    "orderAmount": 100.00,
    "orderStatus": 1,
    "payStatus": 0,
    "orderDetailList": [ ... ]
  }
}
```

> 通过网关访问时需带卖家登录 Cookie（`/order/finish` 的鉴权在 9-7/9-8 完成）：
> `curl -X POST -b cookies-seller.txt "http://localhost:9000/order/finish?orderId=<订单ID>"`。

## 4. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `order/server/src/main/java/com/imooc/order/enums/ResultEnum.java` | 新增 ORDER_NOT_EXIST、ORDER_STATUS_ERROR |
| `order/server/src/main/java/com/imooc/order/repository/OrderDetailRepository.java` | 新增 `findByOrderId` |
| `order/server/src/main/java/com/imooc/order/service/OrderService.java` | 新增 `finish(String)` |
| `order/server/src/main/java/com/imooc/order/service/impl/OrderServiceImpl.java` | 实现完结订单逻辑 |
| `order/server/src/main/java/com/imooc/order/controller/OrderController.java` | 新增 `POST /order/finish` |
