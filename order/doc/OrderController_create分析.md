# OrderController.create 函数分析

> 所属类：`com.imooc.order.controller.OrderController`
> 功能：接收下单请求，校验参数并转换为订单 DTO，调用订单服务创建订单，返回 `orderId`

---

## 1. 概述

- 函数定位：`HTTP POST /order/create` → `OrderController.create()` → `OrderService.create()` → `OrderServiceImpl.create()` → `OrderMasterRepository.save()` → `OrderMaster`（`order_master` 表）
- 入口信息：
  - Controller 类路径：`com.imooc.order.controller.OrderController`，类映射 `@RequestMapping("/order")`
  - 方法路径：`POST /order/create`（`@PostMapping("/create")`）
  - 请求参数：表单参数绑定到 `OrderForm`（`name`、`phone`、`address`、`openid`、`items`），`@Valid` + `BindingResult` 校验
  - 返回类型：`ResultVO<Map<String, String>>`，成功时 `data = {"orderId": "..."}`
- 核心区别：与类似方案的对比表

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 现有方案：Controller 直接接 `OrderForm` | 表单字段由 `@Valid` 绑定校验，`items` 为 JSON 字符串，由 Converter 用 Gson 转 `List<OrderDetail>` | 贴近前端表单提交格式，统一参数校验入口 | `items` 需手动解析 JSON，字段校验只覆盖外层字段，购物车明细无校验 |
| `@RequestBody` 接 JSON DTO | 请求体直接反序列化为 `OrderDTO` | 结构天然对应，无需手写 JSON 转换 | 与前端约定不一致，需改造成嵌套 JSON 请求体，校验需逐层注解 |
| Controller 直接调用 Repository | 控制器里 `new OrderMaster()` + `save()` | 代码最少 | 越过 Service 层，事务、业务规则无法复用，不符合分层规范 |
| 服务层先调用商品服务扣库存再入库 | `OrderServiceImpl.create()` 依次远程查商品、算总价、扣库存、落库 | 完整下单流程，已实现（详见 [OrderServiceImpl.create 分析](OrderServiceImpl_create分析.md)） | 无本地事务与分布式事务补偿，失败时可能部分落库 |

- 调用链：`OrderController.create()` → `OrderForm2OrderDTOConverter.convert()` → `OrderService.create()` → `OrderServiceImpl.create()` → `ProductClient.listForOrder()` / `ProductClient.decreaseStock()`（Feign 调用 product 服务）→ `OrderDetailRepository.save()` / `OrderMasterRepository.save()` → `order_detail`、`order_master`。
- 命令示例：

```bash
curl -X POST http://localhost:8082/order/create \
  -d "name=师兄&phone=18861312412&address=慕课网总部&openid=110110&items=[{\"productId\":\"157875196366160022\",\"productName\":\"皮蛋粥\",\"productPrice\":1.5,\"productQuantity\":2}]"
```

- 限制条件：
  - 需先启动 Eureka 服务端（`8761`），`order` 服务监听 `8082`；
  - 本地 MySQL 已启动，`SpringCloud_Sell` 库存在且 `order_master`、`order_detail` 表已建好；
  - 只接受表单参数（`name`、`phone`、`address`、`openid`、`items` 均不能为空），`items` 必须为合法 JSON 数组且商品明细列表非空；
  - 需先启动 `product` 服务（`8080`）并注册到 Eureka，商品存在且库存充足，否则下单失败；
  - `OrderServiceImpl.create()` 已实现查询商品、计算总价、扣库存与明细/主表入库，详见 [OrderServiceImpl.create 分析](OrderServiceImpl_create分析.md)；
  - 当前无全局异常处理器，`OrderException` 抛出后返回 Spring Boot 默认错误响应（HTTP 500），不是统一 `ResultVO`。

## 2. 主流程图

### 2.1 OrderController.create 主流程

![OrderController.create 主流程](pic/OrderController_create.svg)

### 2.2 分层调用架构

![order 订单服务分层调用](pic/OrderService_layered.svg)

## 3. 主要函数分析

> 说明：`order` 模块没有 `.codegraph` 索引，以下调用集合通过 `Read` 全量阅读源码人工梳理。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `OrderController.create()` | 是 | 展开分析 | 含参数校验、转换、判空多个分支与异常抛出 |
| `OrderForm2OrderDTOConverter.convert()` | 是 | 展开分析 | 含 JSON 解析 try/catch 异常分支与对象转换 |
| `OrderService.create()` | 是 | 展开分析 | 服务接口声明，需与实现类分离说明 |
| `OrderServiceImpl.create()` | 是 | 展开分析 | 含 BeanUtils 拷贝、状态赋值、数据库 IO |
| `OrderMasterRepository.save()` | 是 | 展开分析 | 继承自 `JpaRepository`，执行数据库写操作 |
| `OrderDetailRepository` | 是 | 展开分析（说明） | 已注入但当前未使用 |
| `OrderMaster` / `OrderDetail` | 是 | 展开分析 | JPA 实体，表映射与字段来源 |
| `KeyUtil.genUniqueKey()` | 否 | 汇总表格 | 单行内无分支计算，工具方法 |
| `ResultVOUtil.success()` | 否 | 汇总表格 | 纯构造封装，无分支 |
| `OrderStatusEnum` / `PayStatusEnum` / `ResultEnum` 的 `getCode()` / `getMessage()` | 否 | 汇总表格 | Lombok `@Getter` 生成 |
| 各实体 / DTO / VO 的 getter / setter | 否 | 汇总表格 | Lombok `@Data` 生成 |
| `OrderException` 构造器 | 否 | 汇总表格 | 纯字段赋值 |
| `ProductApplication.main()` | 否 | 汇总表格 | Spring Boot 启动入口 |

### 3.1 OrderController.create（42-62）

所属类 `com.imooc.order.controller.OrderController`（27-63）：`@RestController`、`@RequestMapping("/order")`、`@Slf4j`，通过 `@Autowired` 注入 `OrderService`。

```java
@PostMapping("/create")
public ResultVO<Map<String, String>> create(@Valid OrderForm orderForm,
                       BindingResult bindingResult) {
    if (bindingResult.hasErrors()){
        log.error("【创建订单】参数不正确, orderForm={}", orderForm);
        throw new OrderException(ResultEnum.PARAM_ERROR.getCode(),
                bindingResult.getFieldError().getDefaultMessage());
    }
    // orderForm -> orderDTO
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

- **入口映射**：`@RequestMapping("/order")` + `@PostMapping("/create")` → `POST /order/create`。
- **参数绑定**：`OrderForm` 为 `@Data` 表单对象（`form/OrderForm.java:11-42`），字段 `name`/`phone`/`address`/`openid`/`items` 均用 `@NotEmpty` 标注必填；`@Valid` 触发校验，结果写入紧随其后的 `BindingResult`。
- **校验失败分支**：`bindingResult.hasErrors()` 为真时打印错误日志，并抛出 `OrderException(ResultEnum.PARAM_ERROR.getCode(), fieldError.getDefaultMessage())`；`getFieldError()` 在仅存在全局错误时可能为空。
- **表单转换**：调用静态方法 `OrderForm2OrderDTOConverter.convert(orderForm)` 得到 `OrderDTO`，其中 `items` 由 Gson 解析为 `List<OrderDetail>`。
- **购物车判空**：`CollectionUtils.isEmpty(orderDTO.getOrderDetailList())` 为真时抛出 `OrderException(ResultEnum.CART_EMPTY)`。
- **服务调用**：`orderService.create(orderDTO)` 创建订单，返回 `OrderDTO`。
- **响应组装**：从 `result.getOrderId()` 取订单号放入 `Map`，通过 `ResultVOUtil.success(map)` 包装为 `ResultVO`（`code=0`、`msg="成功"`、`data={"orderId": value}`）。
- **返回值缺失风险**：当前 `OrderServiceImpl.create()` 未把生成的 `orderId` 回填到 `orderDTO`，因此此处 `result.getOrderId()` 为 `null`，返回 `orderId: null`。
- **异常响应**：抛出 `OrderException` 后没有 `@ControllerAdvice` 统一处理，将由 Spring Boot 默认错误处理返回 500 JSON。

### 3.2 OrderService 接口（9-17）

```java
public interface OrderService {

    /**
     * 创建订单
     * @param orderDTO
     * @return
     */
    OrderDTO create(OrderDTO orderDTO);
}
```

**要点**：

- **接口职责**：定义订单业务能力，当前仅 `create(OrderDTO)` 一个方法。
- **接口与实现分离**：控制器只依赖 `OrderService` 接口，实际实现由 `@Service` 标注的 `OrderServiceImpl` 提供，便于替换实现和编写单元测试。
- **入参与返回**：入参为转换后的 `OrderDTO`（买家信息 + 订单明细列表），返回创建后的 `OrderDTO`。

### 3.3 OrderServiceImpl.create（41-87，已实现完整下单流程）

所属类 `com.imooc.order.service.impl.OrderServiceImpl`（29-88）：`@Service`，字段注入 `OrderDetailRepository`、`OrderMasterRepository` 与 Feign 客户端 `ProductClient`。

当前实现依次完成：

1. 生成 `orderId = KeyUtil.genUniqueKey()`；
2. 从 `orderDTO.getOrderDetailList()` 提取商品 ID，调用 `productClient.listForOrder(productIdList)` 查询商品；
3. 双层循环匹配商品，按 `productPrice × productQuantity` 累加 `orderAmount`，`BeanUtils.copyProperties(productInfo, orderDetail)` 回填商品字段并设置 `orderId`、`detailId`，调用 `orderDetailRepository.save(orderDetail)` 保存明细；
4. 将明细映射为 `List<CartDTO>`，调用 `productClient.decreaseStock(cartDTOList)` 扣减库存；
5. 构造 `OrderMaster`，回填 `orderDTO.setOrderId(orderId)` 后拷贝属性，设置总金额、订单状态 `NEW`、支付状态 `WAIT` 与时间，调用 `orderMasterRepository.save(orderMaster)` 保存主表。

**要点**：

- **订单号生成**：`String orderId = KeyUtil.genUniqueKey()` 在方法开头生成，明细、主表、返回 DTO 共用。
- **远程调用**：先 `listForOrder` 查商品，再 `decreaseStock` 扣库存，均通过 Feign 按服务名 `product` 调用。
- **金额计算**：使用 `BigDecimal` 从 0 累加，`orderAmount` 写入 `OrderMaster`，不再硬编码 `5`。
- **明细落库**：每条匹配商品设置 `orderId`、`detailId` 后立即 `save`；明细保存在扣库存之前。
- **返回回填**：`orderDTO.setOrderId(orderId)` 后再拷贝到主表并返回，Controller 可取到真实 `orderId`。
- **无事务**：方法未加 `@Transactional`，中途失败不会回滚已保存的明细。

完整分析、流程图与风险清单见 [OrderServiceImpl.create 分析](OrderServiceImpl_create分析.md)。

### 3.4 Repository 层

#### 3.4.1 OrderMasterRepository（10-11）

文件：`src/main/java/com/imooc/order/repository/OrderMasterRepository.java`

```java
public interface OrderMasterRepository extends JpaRepository<OrderMaster, String> {
}
```

**要点**：

- **继承能力**：未定义自定义方法，直接使用 `JpaRepository` 提供的 `save`、`findById`、`findAll`、`delete` 等；
- **主键类型**：`String` 对应 `OrderMaster.orderId`；
- **数据访问说明**：`save(orderMaster)` 对于主键非空且记录不存在的情况会先 `SELECT` 再 `INSERT`（`merge` 语义），对应表 `order_master`。

#### 3.4.2 OrderDetailRepository（10-11）

文件：`src/main/java/com/imooc/order/repository/OrderDetailRepository.java`

```java
public interface OrderDetailRepository extends JpaRepository<OrderDetail, String> {
}
```

**要点**：

- **状态说明**：已注入到 `OrderServiceImpl`，但当前 `create()` 未调用，属于后续「订单明细入库」会使用的仓储；
- **主键类型**：`String` 对应 `OrderDetail.detailId`，对应表 `order_detail`；
- **数据访问**：暂无方法名派生查询。

### 3.5 Entity 层

#### 3.5.1 OrderMaster（14-48）

文件：`src/main/java/com/imooc/order/dataobject/OrderMaster.java`

```java
@Data
@Entity
public class OrderMaster {
    @Id
    private String orderId;
    private String buyerName;
    private String buyerPhone;
    private String buyerAddress;
    private String buyerOpenid;
    private BigDecimal orderAmount;
    private Integer orderStatus;
    private Integer payStatus;
    private Date createTime;
    private Date updateTime;
}
```

**要点**：

- **表映射**：`@Entity` 未指定 `@Table`，按默认命名策略映射表 `order_master`；
- **主键**：`@Id orderId`，`String` 类型，由 `KeyUtil.genUniqueKey()` 赋值；
- **字段约束（数据库）**：`buyer_*`、`order_amount` 等为 `NOT NULL`；`order_status`/`pay_status` 默认 `0`；`create_time`/`update_time` 为 `NOT NULL DEFAULT CURRENT_TIMESTAMP`，但 JPA 显式插入 `null` 会覆盖默认值，因此业务代码需赋值；
- **状态字段**：`orderStatus` 对应 `OrderStatusEnum`，`payStatus` 对应 `PayStatusEnum`；
- **时间字段**：教程原代码未在 `create()` 中设置，本项目补齐 `new Date()`。

#### 3.5.2 OrderDetail（13-37）

文件：`src/main/java/com/imooc/order/dataobject/OrderDetail.java`

```java
@Data
@Entity
public class OrderDetail {
    @Id
    private String detailId;
    private String orderId;
    private String productId;
    private String productName;
    private BigDecimal productPrice;
    private Integer productQuantity;
    private String productIcon;
}
```

**要点**：

- **表映射**：默认映射表 `order_detail`；
- **主键**：`detailId`，当前 `OrderServiceImpl` 尚未生成/保存明细；
- **关联**：`orderId` 逻辑关联 `order_master.order_id`，数据库无外键约束；
- **缺失字段映射**：表中存在 `create_time`、`update_time`（`NOT NULL DEFAULT CURRENT_TIMESTAMP`），实体未映射，插入时由数据库默认值填充；
- **JSON 来源**：`OrderForm.items` 直接反序列化为 `List<OrderDetail>`，客户端可传入 `detailId`、`orderId` 等字段（当前未做过滤与校验）。

### 3.6 对象转换说明

| 转换 | 位置 | 方式 | 字段映射 | 风险 |
|---|---|---|---|---|
| `OrderForm` → `OrderDTO` | `OrderForm2OrderDTOConverter.convert()`（22-42） | 手写 setter + Gson 解析 `items` | `name`→`buyerName`、`phone`→`buyerPhone`、`address`→`buyerAddress`、`openid`→`buyerOpenid`、`items`(JSON)→`orderDetailList` | Gson 解析失败抛 `OrderException(PARAM_ERROR)`；`items` 为空串时 `fromJson` 可能返回 `null`，随后 `orderDetailList` 为 `null` 由控制器 `CollectionUtils.isEmpty` 拦截 |
| `OrderDTO` → `OrderMaster` | `OrderServiceImpl.create()`（39-40） | `BeanUtils.copyProperties(orderDTO, orderMaster)` | 同名属性 `buyerName`、`buyerPhone`、`buyerAddress`、`buyerOpenid`、`orderAmount`、`orderStatus`、`payStatus`、`orderId` 等 | 依赖字段同名，隐式拷贝；`orderDetailList` 不在 `OrderMaster` 中自动忽略；字段改名会静默丢失 |
| `OrderDTO` → `ResultVO` | `OrderController.create()`（57-61） | 手动提取 `orderId` 到 `Map`，`ResultVOUtil.success()` 包装 | `map["orderId"] = result.getOrderId()` → `ResultVO.data` | `orderDTO.orderId` 当前未回填，结果为 `null`；`ResultVO` 使用原始类型存在 unchecked 告警 |

### 3.7 辅助函数汇总

| 函数 / 类 | 位置 | 作用 |
|---|---|---|
| `KeyUtil.genUniqueKey()` | `utils/KeyUtil.java:15-20` | `synchronized` 生成主键：`System.currentTimeMillis() + (random.nextInt(900000) + 100000)`，格式为 13 位时间戳 + 6 位随机数 |
| `ResultVOUtil.success(Object)` | `utils/ResultVOUtil.java:11-17` | 构造 `ResultVO`，设置 `code=0`、`msg="成功"`、`data=object` |
| `ResultVO<T>` | `VO/ResultVO.java:10-17` | 统一响应包装（`code`、`msg`、`data`） |
| `OrderForm` | `form/OrderForm.java:11-42` | 接收下单表单，`@NotEmpty` 校验五个必填字段 |
| `OrderException` | `exception/OrderException.java:9-22` | 业务运行时异常，携带 `code`，支持 `code+message` 或 `ResultEnum` 构造 |
| `ResultEnum` | `enums/ResultEnum.java:10-24` | 业务错误码：`PARAM_ERROR(1,"参数错误")`、`CART_EMPTY(2,"购物车为空")` |
| `OrderStatusEnum` | `enums/OrderStatusEnum.java:10-23` | 订单状态：`NEW(0)`、`FINISHED(1)`、`CANCEL(2)` |
| `PayStatusEnum` | `enums/PayStatusEnum.java:10-22` | 支付状态：`WAIT(0)`、`SUCCESS(1)` |
| `CartDTO` | `dto/CartDTO.java:10-28` | 购物车项（`productId`、`productQuantity`），`OrderServiceImpl.create()` 中用于构造扣库存请求 |
| `OrderDTO` | `dto/OrderDTO.java:14-41` | 订单业务传输对象：买家信息、金额、状态 + `orderDetailList` |
| `OrderApplication.main()` | `OrderApplication.java:9-11` | Spring Boot 启动入口，加载 Eureka Client、JPA、Web |
| 配置 `application.yml` | `resources/application.yml:1-14` | 应用名 `order`、MySQL 数据源（`SpringCloud_Sell`）、Eureka 地址、端口 `8082` |

### 3.8 OrderForm2OrderDTOConverter.convert（22-42）

```java
public static OrderDTO convert(OrderForm orderForm) {
    Gson gson = new Gson();
    OrderDTO orderDTO = new OrderDTO();
    orderDTO.setBuyerName(orderForm.getName());
    orderDTO.setBuyerPhone(orderForm.getPhone());
    orderDTO.setBuyerAddress(orderForm.getAddress());
    orderDTO.setBuyerOpenid(orderForm.getOpenid());

    List<OrderDetail> orderDetailList = new ArrayList<>();
    try {
        orderDetailList = gson.fromJson(orderForm.getItems(),
                new TypeToken<List<OrderDetail>>() {
                }.getType());
    } catch (Exception e) {
        log.error("【json转换】错误, string={}", orderForm.getItems());
        throw new OrderException(ResultEnum.PARAM_ERROR);
    }
    orderDTO.setOrderDetailList(orderDetailList);

    return orderDTO;
}
```

**要点**：

- **字段映射**：表单四个买家字段手动映射到 `OrderDTO` 对应的 `buyer*` 字段。
- **Gson 解析**：使用 `TypeToken<List<OrderDetail>>` 保留泛型，将 `items` 字符串转为明细列表。
- **异常分支**：任何解析异常记录日志并抛出 `OrderException(ResultEnum.PARAM_ERROR)`（错误码 1）。
- **边界情况**：`items` 为合法 JSON `"null"` 或空串时，`gson.fromJson` 可能返回 `null`/抛异常，需由调用方判空或补充校验。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 分层结构 | `controller` → `service` 接口 → `service.impl` → `repository` → JPA 实体，职责清晰 |
| 参数校验 | `@Valid` + `BindingResult` + `@NotEmpty`，校验失败统一抛出 `OrderException(PARAM_ERROR)` |
| 表单到 DTO 转换 | 独立 `OrderForm2OrderDTOConverter`，控制器不直接处理 JSON 细节 |
| 统一成功响应 | `ResultVOUtil.success()` 返回 `ResultVO`，`code=0`、`msg="成功"` |
| 订单号生成 | `KeyUtil.genUniqueKey()` 生成时间戳 + 随机数主键，`synchronized` 保证单 JVM 串行 |
| 状态枚举化 | 订单状态、支付状态、业务错误码均使用枚举，避免硬编码数字 |
| 构造器注入 vs 字段注入 | 当前为 `@Autowired` 字段注入（教程写法） |
| 事务与远程调用 | 已通过 Feign 完成商品查询与扣库存；本地事务与分布式一致性尚未处理 |
| 数据库配置 | MySQL 8 驱动 + `serverTimezone=Asia/Shanghai` + Eureka 注册，端口 `8082` |

## 5. 已知问题 / 风险

- **部分落库风险**：`OrderServiceImpl.create()` 无 `@Transactional`，明细先逐条 `save` 再远程扣库存，若扣库存失败或主表保存失败，已保存的明细不会回滚。
- **商品不存在时静默跳过**：内层循环只处理匹配到的商品，未匹配的商品不会报错也不会保存明细，可能少算金额、少扣库存。
- **远程调用异常未统一处理**：product 不可用或库存不足时 Feign 抛 `FeignException`，接口返回默认 500。
- **缺少全局异常处理**：`OrderException` 直接抛出且无 `@ControllerAdvice`，前端收到的是 Spring Boot 默认 500 错误体而非统一 `ResultVO`；`OrderException.code` 也无 getter，外部拿不到错误码。
- **参数校验细节**：`bindingResult.getFieldError()` 在存在全局错误（对象级错误）时可能为 `null`；`OrderForm` 使用已废弃的 `org.hibernate.validator.constraints.NotEmpty`，应使用 `javax.validation.constraints.NotBlank/NotEmpty`。
- **购物车明细无校验**：`items` 直接反序列化为 `OrderDetail` 实体，未校验 `productQuantity` 正数、单价、商品是否存在；客户端可注入 `detailId`、`orderId` 等字段。
- **无事务控制**：`create()` 无 `@Transactional`，后续同时写主表、明细表与远程扣库存时可能出现部分成功、数据不一致。
- **主键生成风险**：`KeyUtil` 使用毫秒时间戳 + 6 位随机数，高并发下同一毫秒仍可能碰撞；仅 `synchronized` 单 JVM 有效，多实例部署不保证全局唯一；每次调用 `new Random()` 开销不必要。
- **时间字段手工赋值**：`createTime`/`updateTime` 由业务代码设置（教程原代码未设置会触发数据库非空错误），缺少统一自动填充（Auditing / `@CreationTimestamp`）；`OrderMaster.setCreateTime` 等逻辑与说明存在重复维护成本。
- **隐式属性拷贝**：`BeanUtils.copyProperties(orderDTO, orderMaster)` 依赖字段同名，字段改名会静默丢失；后续若增加同名不同义字段可能误拷贝。
- **原始类型与告警**：`ResultVOUtil.success()` 返回原始 `ResultVO`，`OrderController.create()` 声明的 `ResultVO<Map<String, String>>` 与 `ResultVO` 存在 unchecked 告警。
- **包名不规范**：`com.imooc.order.VO` 包名大写，不符合 Java 包名小写习惯。
- **配置明文与环境硬编码**：`application.yml` 中数据库账号密码 `root/123456` 明文、MySQL/Eureka 地址写死本机，未使用环境变量或配置中心。
- **无业务层/控制层测试**：当前仅有 `OrderMasterRepositoryTest` 集成测试（依赖真实 MySQL/Eureka），`OrderServiceImpl`、`OrderController` 无测试覆盖。
- **Maven 插件 skip**：`spring-boot-maven-plugin` 配置了 `<skip>true</skip>`，命令行 `mvn spring-boot:run` 与 `repackage` 被跳过，影响命令行运行与可执行 jar 打包。

## 6. 建议改进方向

- `OrderServiceImpl.create()` 已实现商品查询、总价计算、扣库存与入库；后续建议调整为先校验/扣库存再批量落库，并补充 `@Transactional` 与远程异常处理（详见 [OrderServiceImpl.create 分析](OrderServiceImpl_create分析.md)）。
- 为 `create()` 添加 `@Transactional(rollbackFor = Exception.class)`，出现异常或远程扣库存失败时回滚订单主表/明细。
- 增加全局异常处理器（如 `@RestControllerAdvice` 的 `OrderExceptionHandler`），捕获 `OrderException` 并转换为 `ResultVO`（`code`、`msg`），同时为 `OrderException` 暴露 `getCode()`。
- 将 `OrderForm` 的 `@NotEmpty` 替换为 `javax.validation.constraints.NotBlank` / `NotEmpty`，并处理全局错误与 `getFieldError()` 可能为空的情况（如 `getAllErrors().get(0)`）。
- 将 `items` 改为接收专用 DTO（如 `OrderItemForm`）或在解析后校验 `productQuantity > 0`、忽略客户端传入的 `detailId`/`orderId`；控制器层校验购物车长度上限。
- 主键改用 `UUID`、雪花算法或数据库序列，或至少改成单例 `ThreadLocalRandom` 并加入进程/实例标识，避免多实例并发碰撞。
- 用显式转换方法（手写 mapper 或 MapStruct）替代 `BeanUtils.copyProperties`，字段变更可在编译期发现。
- 实体时间字段改用 JPA Auditing（`@CreatedDate`/`@LastModifiedDate` + `@EnableJpaAuditing`）或 `@Column(nullable = false)` 配合默认值，避免每个创建入口手动 `new Date()`。
- 将 `ResultVOUtil.success()` 改为泛型 `public static <T> ResultVO<T> success(T data)`，控制器返回 `ResultVO<Map<String, String>>` 时消除原始类型告警。
- 将 `VO` 包重命名为小写 `vo`（同步修改目录与 import）。
- 数据库账号密码、MySQL 地址、Eureka 地址改用环境变量占位（如 `${DB_PASSWORD}`、`${EUREKA_URL:http://localhost:8761/eureka/}`），支持多环境部署。
- 为 `OrderServiceImpl` 编写 Mock Repository 的单元测试、为 `OrderController` 编写 MockMvc 测试，覆盖参数校验失败、购物车为空、下单成功等分支。
- 移除 `pom.xml` 中 `spring-boot-maven-plugin` 的 `<skip>true</skip>`，恢复命令行运行与可执行 jar 打包。
