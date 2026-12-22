# OrderServiceImpl.create 函数分析

> 所属类：`com.imooc.order.service.impl.OrderServiceImpl`
> 功能：下单核心编排：调用 product 服务查询商品信息、计算订单总价并回填明细、调用 product 服务扣减库存、将订单明细与订单主表写入数据库，返回带 `orderId` 的 `OrderDTO`
> 相关文档：[OrderController.create 分析](OrderController_create分析.md) | [ClientController.getProductList 分析](ClientController_getProductList分析.md) | [ClientController.productDecreaseStock 分析](ClientController_productDecreaseStock分析.md)

---

## 1. 概述

- 函数定位：`HTTP POST /order/create` → `OrderController.create()` → `OrderServiceImpl.create()` → `ProductClient.listForOrder()` / `ProductClient.decreaseStock()`（Feign 调用 product）→ `OrderDetailRepository.save()` / `OrderMasterRepository.save()` → `order_detail`、`order_master` 表
- 入口信息：
  - 类路径：`com.imooc.order.service.impl.OrderServiceImpl`，实现接口 `OrderService`
  - 方法：`OrderDTO create(OrderDTO orderDTO)`（#41-87）
  - 依赖：`OrderDetailRepository`、`OrderMasterRepository`、`ProductClient`（Feign，服务名 `product`）
  - 调用方：`OrderController.create()`，成功后取 `result.getOrderId()` 封装为 `ResultVO`
- 核心区别：与类似方案的对比表

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 现有方案：Feign 远程编排 + 本地落库 | 先查商品、双层循环算总价并保存明细，再 Feign 扣库存，最后保存订单主表 | 按步骤实现下单主流程，打通 order ↔ product 服务调用，金额由商品单价实时计算 | 无事务、无分布式事务/补偿；明细先落库后扣库存，中途失败产生脏数据；无入参校验与并发控制 |
| Seata 分布式事务 | 对本地事务与远程扣库存统一管理 | 跨服务一致性有保障 | 需引入 Seata 中间件与配置，复杂度高 |
| 本地消息表 / MQ 最终一致 | 下单先落库，扣库存异步执行并补偿 | 解耦、可重试、削峰 | 流程复杂，需可靠消息与幂等设计 |
| 只保存主表（原 TODO 版本） | 不调用商品服务，金额写死 `5` | 实现最简单 | 金额错误、无订单明细、无库存扣减，流程不完整 |

- 调用链：
  - `OrderServiceImpl.create(#41-87)` → `KeyUtil.genUniqueKey(#43)` 生成 `orderId`
  - `OrderServiceImpl.create(#46-49)` → `ProductClient.listForOrder(#22-23)` → product `POST /product/listForOrder` → `ProductServiceImpl.findList` → `ProductInfoRepository.findByProductIdIn`
  - `OrderServiceImpl.create(#52-67)` → `BeanUtils.copyProperties` / `KeyUtil.genUniqueKey` → `OrderDetailRepository.save(#64)`
  - `OrderServiceImpl.create(#70-73)` → `ProductClient.decreaseStock(#25-26)` → product `POST /product/decreaseStock` → `ProductServiceImpl.decreaseStock`
  - `OrderServiceImpl.create(#76-85)` → `OrderMasterRepository.save(#85)` → `order_master` 表
- 命令示例：

```bash
curl -X POST http://localhost:8082/order/create \
  -d "name=张三&phone=18868822111&address=慕课网总部&openid=ew3euwhd7sjw9diwkq&items=[{\"productId\":\"157875196366160022\",\"productQuantity\":2},{\"productId\":\"164103465734242707\",\"productQuantity\":1}]"
```

- 限制条件：
  - 需先启动 Eureka（`8761`）、product（`8080`）、order（`8082`）与本地 MySQL；
  - product 服务需已注册到 Eureka，且商品 ID 在 `product_info` 中存在、库存充足；
  - `OrderForm.items` 必须是合法 JSON 数组，且解析出的 `orderDetailList` 非空（由 `OrderController` 校验）；
  - 商品扣库存失败时 product 侧抛 `ProductException` 返回 500，Feign 在 order 侧抛 `FeignException`，接口返回 500；
  - 成功响应结构为 `{"code":0,"msg":"成功","data":{"orderId":"..."}}`。

## 2. 主流程图

### 2.1 OrderServiceImpl.create 主流程

![OrderServiceImpl.create 主流程](pic/OrderServiceImpl_create.svg)

### 2.2 跨服务分层调用架构

![OrderServiceImpl.create 分层调用](pic/OrderServiceImpl_create_layered.svg)

## 3. 主要函数分析

> 说明：`order` 模块未建立 `.codegraph` 索引，调用关系通过 `Read` 阅读源码梳理。本节聚焦 `OrderServiceImpl.create`；Controller 层与 Feign 客户端接口一并说明。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `OrderServiceImpl.create()` | 是 | 展开分析 | 下单核心编排，含 Stream、双层循环、远程调用与多次数据库写 |
| `OrderController.create()` | 是 | 展开分析（上游入口） | 参数校验、Form→DTO 转换、调用 Service 并封装响应 |
| `ProductClient.listForOrder()` | 是 | 展开分析（Feign 接口） | 批量查询商品信息 |
| `ProductClient.decreaseStock()` | 是 | 展开分析（Feign 接口） | 远程扣减库存 |
| `KeyUtil.genUniqueKey()` | 否 | 汇总表格 | 生成订单号/明细 ID |
| `BeanUtils.copyProperties()` | 否 | 汇总表格 | Spring 属性拷贝 |
| `OrderDetailRepository.save()` | 是 | 展开分析 | 写入 `order_detail` 表 |
| `OrderMasterRepository.save()` | 是 | 展开分析 | 写入 `order_master` 表 |
| `OrderStatusEnum` / `PayStatusEnum` | 否 | 汇总表格 | Lombok `@Getter` 枚举 |
| 流式 API（`stream/map/collect`） | 否 | 汇总表格 | JDK 8 Stream |

### 3.1 OrderServiceImpl.create（41-87）

所属类 `com.imooc.order.service.impl.OrderServiceImpl`（29-88）：`@Service`，字段注入 `OrderDetailRepository`（32-33）、`OrderMasterRepository`（35-36）、`ProductClient`（38-39）。

```java
@Override
public OrderDTO create(OrderDTO orderDTO) {
    String orderId = KeyUtil.genUniqueKey();

    //查询商品信息(调用商品服务)
    List<String> productIdList = orderDTO.getOrderDetailList().stream()
            .map(OrderDetail::getProductId)
            .collect(Collectors.toList());
    List<ProductInfo> productInfoList = productClient.listForOrder(productIdList);

    //计算总价
    BigDecimal orderAmount = new BigDecimal(BigInteger.ZERO);
    for (OrderDetail orderDetail : orderDTO.getOrderDetailList()) {
        for (ProductInfo productInfo : productInfoList) {
            if (productInfo.getProductId().equals(orderDetail.getProductId())) {
                //单价*数量
                orderAmount = productInfo.getProductPrice()
                        .multiply(new BigDecimal(orderDetail.getProductQuantity()))
                        .add(orderAmount);
                BeanUtils.copyProperties(productInfo, orderDetail);
                orderDetail.setOrderId(orderId);
                orderDetail.setDetailId(KeyUtil.genUniqueKey());
                //订单详情入库
                orderDetailRepository.save(orderDetail);
            }
        }
    }

    //扣库存(调用商品服务)
    List<CartDTO> cartDTOList = orderDTO.getOrderDetailList().stream()
            .map(e -> new CartDTO(e.getProductId(), e.getProductQuantity()))
            .collect(Collectors.toList());
    productClient.decreaseStock(cartDTOList);

    //订单入库
    OrderMaster orderMaster = new OrderMaster();
    orderDTO.setOrderId(orderId);
    BeanUtils.copyProperties(orderDTO, orderMaster);
    orderMaster.setOrderAmount(orderAmount);
    orderMaster.setOrderStatus(OrderStatusEnum.NEW.getCode());
    orderMaster.setPayStatus(PayStatusEnum.WAIT.getCode());
    orderMaster.setCreateTime(new Date());
    orderMaster.setUpdateTime(new Date());

    orderMasterRepository.save(orderMaster);
    return orderDTO;
}
```

**要点**：

- **先生成订单 ID**：方法开头 `String orderId = KeyUtil.genUniqueKey()`，后续明细与主表共用同一 `orderId`，保证关联。
- **步骤 1：查询商品信息**：用 Stream 从 `orderDTO.getOrderDetailList()` 提取 `productId` 列表，调用 `productClient.listForOrder(productIdList)` 远程批量查询，返回 `List<ProductInfo>`。
- **步骤 2：计算总价并回填明细**：`orderAmount` 初始为 `new BigDecimal(BigInteger.ZERO)`；外层遍历订单明细、内层遍历远程商品，按 `productId` 匹配后：
  - `orderAmount += productInfo.getProductPrice() * orderDetail.getProductQuantity()`（`BigDecimal.multiply` 后 `.add(orderAmount)`）；
  - `BeanUtils.copyProperties(productInfo, orderDetail)` 把 `productName`、`productPrice`、`productIcon` 等商品字段复制到 `OrderDetail`；
  - `orderDetail.setOrderId(orderId)`、`orderDetail.setDetailId(KeyUtil.genUniqueKey())` 设置关联订单与明细主键；
  - `orderDetailRepository.save(orderDetail)` 立即保存明细入库（在循环内逐条 `save`）。
- **步骤 3：扣库存**：将 `orderDetailList` 用 Stream 映射为 `List<CartDTO>`（`productId`、`productQuantity`），调用 `productClient.decreaseStock(cartDTOList)` 远程扣减库存。
- **步骤 4：订单入库**：新建 `OrderMaster`，先 `orderDTO.setOrderId(orderId)` 再 `BeanUtils.copyProperties(orderDTO, orderMaster)` 拷贝买家信息与订单号；设置 `orderAmount` 为计算出的总价、`orderStatus = NEW(0)`、`payStatus = WAIT(0)`、创建/更新时间，`orderMasterRepository.save(orderMaster)` 保存。
- **返回结果**：返回 `orderDTO`（含生成的 `orderId` 与已回填的明细），由 Controller 取 `orderId` 返回前端。
- **无事务注解**：方法没有 `@Transactional`，本地两次写库（明细、主表）与远程调用之间任何一步失败都不会回滚已写入数据。

### 3.2 OrderController.create（上游入口，42-62）

所属类 `com.imooc.order.controller.OrderController`（27-63）：`@RestController`、`@RequestMapping("/order")`、`@Slf4j`。

```java
@PostMapping("/create")
public ResultVO<Map<String, String>> create(@Valid OrderForm orderForm,
                       BindingResult bindingResult) {
    if (bindingResult.hasErrors()){
        log.error("【创建订单】参数不正确, orderForm={}", orderForm);
        throw new OrderException(ResultEnum.PARAM_ERROR.getCode(),
                bindingResult.getFieldError().getDefaultMessage());
    }
    OrderDTO orderDTO = OrderForm2OrderDTOConverter.convert(orderForm);
    if (CollectionUtils.isEmpty(orderDTO.getOrderDetailList())) {
        log.error("【创建订单】购物车信息为空");
        throw new OrderException(ResultEnum.CART_EMPTY);
    }

    OrderDTO result = orderService.create(orderDTO);

    Map<String, String> map = new HashMap<>();
    map.put("orderId", result.getOrderId());
    return ResultVOUtil.success(map);
}
```

**要点**：

- **参数校验**：`@Valid OrderForm` 校验收货信息与 `items` 非空，失败抛 `OrderException(PARAM_ERROR)`。
- **转换与判空**：`OrderForm2OrderDTOConverter.convert(orderForm)` 用 Gson 将 `items` JSON 解析为 `List<OrderDetail>`；为空抛 `CART_EMPTY`。
- **调用 Service 并封装**：调用 `orderService.create(orderDTO)`，成功后将 `result.getOrderId()` 放入 Map 返回 `ResultVO`（`code=0, msg="成功"`）。

### 3.3 ProductClient.listForOrder / decreaseStock（Feign 接口，22-26）

所属接口 `com.imooc.order.client.ProductClient`（16-27）：`@FeignClient(name = "product")`。

```java
@PostMapping("/product/listForOrder")
List<ProductInfo> listForOrder(@RequestBody List<String> productIdList);

@PostMapping("/product/decreaseStock")
void decreaseStock(@RequestBody List<CartDTO> cartDTOList);
```

**要点**：

- **服务名与路径**：服务名 `product` 经 LoadBalancer 解析实例；路径包含 product 侧类级 `/product` 前缀。
- **`listForOrder`**：入参为商品 ID 列表（JSON 数组），返回 `List<ProductInfo>`，order 侧用同名字段 DTO 承接反序列化。
- **`decreaseStock`**：入参为 `List<CartDTO>`（JSON 数组），返回 `void`；product 侧成功无响应体，失败返回 500 导致 Feign 抛 `FeignException`。
- **远程调用顺序**：先查商品（获取价格与名称），再扣库存；两者均为同步阻塞调用。

### 3.4 OrderDetailRepository.save / OrderMasterRepository.save

**要点**：

- **`orderDetailRepository.save(orderDetail)`**（#64）：循环内对每条匹配到的明细执行保存，实体无 `@Id` 预设值时因 `detailId` 已由 `KeyUtil` 生成，按主键策略写入 `order_detail` 表；商品数 N 时产生 N 次 `insert`。
- **`orderMasterRepository.save(orderMaster)`**（#85）：写入 `order_master` 表，`orderId` 为手动生成的主键；`orderAmount` 来自计算总价，不再是硬编码 `5`。
- **写入顺序**：明细保存发生在扣库存之前；扣库存成功后才保存订单主表。

### 辅助函数

| 函数 | 说明 |
|---|---|
| `KeyUtil.genUniqueKey()` | `synchronized` 生成“时间戳 + 6 位随机数”的唯一 ID，用于 `orderId`、`detailId` |
| `BeanUtils.copyProperties(source, target)` | Spring 属性拷贝，按同名属性复制；`productInfo -> orderDetail` 复制商品字段，`orderDTO -> orderMaster` 复制买家字段 |
| `OrderStatusEnum.NEW.getCode()` / `PayStatusEnum.WAIT.getCode()` | Lombok `@Getter` 生成，返回 `0` |
| `Stream.map/collect` | JDK 8 Stream API，提取商品 ID 与构造 `CartDTO` 列表 |
| `BigDecimal.multiply/add` | JDK 金额运算，避免浮点精度问题 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 打通完整下单链路 | 商品查询、总价计算、库存扣减、订单主表与明细落库串联为一次下单流程 |
| 金额实时计算 | 以 product 服务返回的 `productPrice × productQuantity` 累加，替换原硬编码 `new BigDecimal(5)` |
| 商品信息回填明细 | `BeanUtils.copyProperties(productInfo, orderDetail)` 补齐 `productName`、`productPrice`、`productIcon`，明细保存后可直接展示 |
| 订单号复用 | 方法开头生成 `orderId`，明细、主表与返回 DTO 共用，保证关联一致 |
| 使用 Feign 跨服务调用 | 复用 `ProductClient` 的 `listForOrder` 与 `decreaseStock`，不感知服务地址 |
| 使用 `BigDecimal` 与 `BigInteger.ZERO` 初始化金额 | 符合金额计算规范 |

## 5. 已知问题 / 风险

- **无事务控制**：`create()` 未加 `@Transactional`；明细先逐条 `save`，若后续扣库存失败或主表保存失败，已插入的 `order_detail` 不会回滚，出现“有明细无订单”的脏数据。
- **无分布式事务/补偿**：本地写库与远程扣库存不在同一事务，扣库存成功后若主表保存失败，库存已扣但订单不存在；扣库存失败时明细已保存。
- **商品不存在时静默忽略**：内层循环仅匹配存在的商品；若某个 `productId` 在 product 服务中不存在，不抛异常、不保存该明细、不计入总价，订单仍会生成，导致少扣库存、少算金额。
- **未校验商品状态**：下单不检查 `productStatus` 是否为在架，下架商品也可下单。
- **扣库存与明细顺序不合理**：明细先入库再扣库存，业务上通常应先校验/扣库存，再统一落库（配合事务）。
- **无入参校验**：若 `orderDTO.getOrderDetailList()` 为 `null` 会在 Stream 处抛 `NullPointerException`；`productQuantity` 为 `null` 或负数时会在 `new BigDecimal(...)` 或扣库存处出错/异常增加库存。
- **重复商品未合并**：`items` 中同一 `productId` 出现多次会分别累加金额并分别扣库存，明细也会拆成多条；product 侧扣库存接口对重复项逐个扣减。
- **远程调用异常直接 500**：product 不可用、库存不足时 Feign 抛 `FeignException`，无全局异常处理，返回默认 500，无统一错误码。
- **明细逐条保存（N 次 insert）**：循环内 `orderDetailRepository.save` 产生多次数据库写，可用 `saveAll` 优化。
- **无幂等控制**：重复提交会生成多笔订单并重复扣库存。
- **并发超卖**：库存扣减依赖 product 侧非原子实现，高并发下存在超卖风险。

## 6. 建议改进方向

1. 为 `create()` 增加 `@Transactional(rollbackFor = Exception.class)`，并调整顺序：先远程校验/扣库存（或先完成全部校验），再批量保存明细与主表。
2. 校验商品匹配结果：若 `orderDetailList` 中存在未查询到的 `productId`，应抛业务异常（如 `ORDER_NOT_EXIST` / `PRODUCT_NOT_EXIST`），而不是静默跳过。
3. 校验商品状态与数量：仅允许在架商品下单，`productQuantity` 必须为正整数，并对同一商品 ID 做合并或限制。
4. 远程失败与异常统一处理：捕获 `FeignException` 转换为业务异常/统一 `ResultVO` 响应；必要时引入 Seata 或本地消息表 + MQ 实现最终一致补偿。
5. 订单号与明细 ID 生成后先做幂等校验（如按请求号去重），防止重复下单与重复扣库存。
6. 明细保存改为收集后 `saveAll`，减少数据库交互次数。
7. 补充单元测试/集成测试覆盖：正常下单、商品不存在、库存不足、重复商品、空明细等场景。
