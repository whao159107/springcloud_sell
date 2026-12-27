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

## 3. 结合真实下单例子理解（表数据 + 接口行为）

下面用一次真实下单产生的数据说明「完结订单」在两张表上做了什么。

### 3.1 下单结果

执行 `POST http://localhost:8082/order/create` 后返回：

```json
{
  "code": 0,
  "msg": "成功",
  "data": {
    "orderId": "1798370887650760771"
  }
}
```

此时数据库 `SpringCloud_Sell` 中写入了一张「新订单」：

**`order_master`（订单主表）**

| 字段 | 值 | 说明 |
|---|---|---|
| order_id | 1798370887650760771 | 订单号（主键） |
| buyer_name | 张三 | 买家姓名 |
| buyer_phone | 18868822111 | 买家电话 |
| buyer_address | 慕课网总部 | 买家地址 |
| buyer_openid | ew3euwhd7sjw9diwkq | 买家 openid |
| order_amount | 0.04 | 订单总金额（0.01×2 + 0.02×1） |
| order_status | 0 | 0=新订单（NEW） |
| pay_status | 0 | 0=未支付 |
| create_time | 2026-12-27 19:28:08 | 创建时间 |
| update_time | 2026-12-27 19:28:08 | 更新时间 |

**`order_detail`（订单明细表）**

| detail_id | order_id | product_id | product_name | product_price | product_quantity |
|---|---|---|---|---|---|
| 1798370887665797148 | 1798370887650760771 | 157875196366160022 | 皮蛋粥 | 0.01 | 2 |
| 1798370887684187627 | 1798370887650760771 | 164103465734242707 | 蜜汁鸡翅 | 0.02 | 1 |

两张表通过 `order_id` 关联：主表 1 条记录，明细表 2 条记录。

### 3.2 调用完结订单接口：`finish` 的每一步在表上做了什么

调用 `POST http://localhost:8082/order/finish?orderId=1798370887650760771`，代码执行与表操作的对应关系：

| 步骤 | 代码 | 对应表操作 | 本例结果 |
|---|---|---|---|
| 1. 先查询订单 | `orderMasterRepository.findById(orderId)` | `select * from order_master where order_id = '1798370887650760771'` | 查到记录，`order_status = 0（NEW）` |
| 2. 判断订单状态 | `OrderStatusEnum.NEW.getCode().equals(orderMaster.getOrderStatus())` | 读取 `order_master.order_status` 比较 | `0 == 0`，校验通过 |
| 3. 修改订单状态为完结 | `orderMaster.setOrderStatus(FINISHED(1))` + `orderMasterRepository.save(orderMaster)` | `update order_master set order_status = 1, ... where order_id = '1798370887650760771'` | `order_status: 0 → 1`；`update_time` 由数据库 `ON UPDATE CURRENT_TIMESTAMP` 自动刷新 |
| 4. 查询订单详情 | `orderDetailRepository.findByOrderId(orderId)` | `select * from order_detail where order_id = '1798370887650760771'` | 查到 2 条明细（皮蛋粥、蜜汁鸡翅） |
| 5. 组装返回 | `BeanUtils.copyProperties(orderMaster, orderDTO)` + `orderDTO.setOrderDetailList(list)` | 不涉及表操作 | 返回主表字段 + 2 条明细 |

### 3.3 完结后表数据变化

| 表 / 字段 | 完结前 | 完结后 |
|---|---|---|
| `order_master.order_status` | 0（新订单） | **1（完结 FINISHED）** |
| `order_master.update_time` | 2026-12-27 19:28:08 | 自动刷新为当前时间 |
| `order_master.pay_status` | 0 | 0（不变） |
| `order_master` 其他字段 | 张三 / 0.04 等 | 不变 |
| `order_detail` 两条明细 | 皮蛋粥 ×2、蜜汁鸡翅 ×1 | 不变（完结只改主表状态） |

```
order_status 状态流转：0 新订单(NEW) ──完结──> 1 完结(FINISHED)
                      2 取消(CANCEL)
```

### 3.4 接口返回（成功）

```json
{
  "code": 0,
  "msg": "成功",
  "data": {
    "orderId": "1798370887650760771",
    "buyerName": "张三",
    "buyerPhone": "18868822111",
    "buyerAddress": "慕课网总部",
    "buyerOpenid": "ew3euwhd7sjw9diwkq",
    "orderAmount": 0.04,
    "orderStatus": 1,
    "payStatus": 0,
    "orderDetailList": [
      {
        "detailId": "1798370887665797148",
        "orderId": "1798370887650760771",
        "productId": "157875196366160022",
        "productName": "皮蛋粥",
        "productPrice": 0.01,
        "productQuantity": 2,
        "productIcon": "//fuss10.elemecdn.com/0/49/65d10ef215d3c770ebb2b5ea962a7jpeg.jpeg"
      },
      {
        "detailId": "1798370887684187627",
        "orderId": "1798370887650760771",
        "productId": "164103465734242707",
        "productName": "蜜汁鸡翅",
        "productPrice": 0.02,
        "productQuantity": 1,
        "productIcon": "//fuss10.elemecdn.com/7/4a/f307f56216b03f067155aec8b124ejpeg.jpeg"
      }
    ]
  }
}
```

### 3.5 异常情况对应

| 再次调用 | 表上判断 | 返回 |
|---|---|---|
| 再次完结同一个 `1798370887650760771` | 查到订单，但 `order_status` 已是 `1`，不等于 `NEW(0)` | `{"code":4,"msg":"订单状态错误","data":null}` |
| 完结不存在的订单 `orderId=not_exist` | `order_master` 查不到记录 | `{"code":3,"msg":"订单不存在","data":null}` |

## 4. 测试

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

## 5. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `order/server/src/main/java/com/imooc/order/enums/ResultEnum.java` | 新增 ORDER_NOT_EXIST、ORDER_STATUS_ERROR |
| `order/server/src/main/java/com/imooc/order/repository/OrderDetailRepository.java` | 新增 `findByOrderId` |
| `order/server/src/main/java/com/imooc/order/service/OrderService.java` | 新增 `finish(String)` |
| `order/server/src/main/java/com/imooc/order/service/impl/OrderServiceImpl.java` | 实现完结订单逻辑 |
| `order/server/src/main/java/com/imooc/order/controller/OrderController.java` | 新增 `POST /order/finish` |
