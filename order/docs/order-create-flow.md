# order 下单流程（DTO、服务层、控制器）说明

> 分支：`order_4.10`

## 1. 概述

完善订单服务下单链路代码：新增 DTO、订单服务接口与实现、主键工具类、下单控制器及其配套的表单、转换器、异常、统一响应等类。

| 文件 | 类型 | 说明 |
|---|---|---|
| `src/main/java/com/imooc/order/dto/CartDTO.java` | 新增 | 购物车项 DTO（`productId`、`productQuantity`），供后续扣库存使用 |
| `src/main/java/com/imooc/order/dto/OrderDTO.java` | 新增 | 订单业务 DTO（买家信息、金额、状态 + `List<OrderDetail>`） |
| `src/main/java/com/imooc/order/service/OrderService.java` | 新增 | 订单服务接口，定义 `create(OrderDTO)` |
| `src/main/java/com/imooc/order/service/impl/OrderServiceImpl.java` | 新增 | 订单服务实现，订单主表入库 |
| `src/main/java/com/imooc/order/utils/KeyUtil.java` | 新增 | 主键生成工具（时间戳 + 6 位随机数） |
| `src/main/java/com/imooc/order/controller/OrderController.java` | 新增 | `POST /order/create` 下单接口 |
| `src/main/java/com/imooc/order/form/OrderForm.java` | 新增 | 下单表单参数与 `@NotEmpty` 校验 |
| `src/main/java/com/imooc/order/converter/OrderForm2OrderDTOConverter.java` | 新增 | 表单转 DTO，Gson 解析 `items` |
| `src/main/java/com/imooc/order/exception/OrderException.java` | 新增 | 订单业务异常 |
| `src/main/java/com/imooc/order/VO/ResultVO.java` | 新增 | 统一响应包装 |
| `src/main/java/com/imooc/order/utils/ResultVOUtil.java` | 新增 | 成功响应构造工具 |
| `pom.xml` | 修改 | 新增 `spring-boot-starter-validation`、`gson` 依赖 |

## 2. 调用链

```text
POST /order/create
  → OrderController.create()            参数校验、表单转 DTO、购物车判空
    → OrderForm2OrderDTOConverter.convert()
    → OrderService.create()（接口）
      → OrderServiceImpl.create()       拷贝属性、生成订单号、设置状态与时间
        → KeyUtil.genUniqueKey()
        → OrderMasterRepository.save()
          → OrderMaster（order_master 表）
  → ResultVOUtil.success(map)           返回 {"code":0,"msg":"成功","data":{"orderId":...}}
```

## 3. DTO

### 3.1 OrderDTO

文件：`src/main/java/com/imooc/order/dto/OrderDTO.java`

```java
@Data
public class OrderDTO {
    private String orderId;
    private String buyerName;
    private String buyerPhone;
    private String buyerAddress;
    private String buyerOpenid;
    private BigDecimal orderAmount;
    private Integer orderStatus;
    private Integer payStatus;
    private List<OrderDetail> orderDetailList;
}
```

### 3.2 CartDTO

文件：`src/main/java/com/imooc/order/dto/CartDTO.java`

```java
@Data
public class CartDTO {
    private String productId;
    private Integer productQuantity;

    public CartDTO() {
    }

    public CartDTO(String productId, Integer productQuantity) {
        this.productId = productId;
        this.productQuantity = productQuantity;
    }
}
```

## 4. OrderService 接口与实现

### 4.1 OrderService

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

### 4.2 OrderServiceImpl

```java
@Service
public class OrderServiceImpl implements OrderService {

    @Autowired
    private OrderDetailRepository orderDetailRepository;

    @Autowired
    private OrderMasterRepository orderMasterRepository;

    @Override
    public OrderDTO create(OrderDTO orderDTO) {
        //TODO 查询商品信息(调用商品服务)
        //TODO 计算总价
        //TODO 扣库存(调用商品服务)

        //订单入库
        OrderMaster orderMaster = new OrderMaster();
        BeanUtils.copyProperties(orderDTO, orderMaster);
        orderMaster.setOrderAmount(new BigDecimal(5));
        orderMaster.setOrderStatus(OrderStatusEnum.NEW.getCode());
        orderMaster.setPayStatus(PayStatusEnum.WAIT.getCode());
        orderMaster.setOrderId(KeyUtil.genUniqueKey());
        orderMaster.setCreateTime(new Date());
        orderMaster.setUpdateTime(new Date());

        orderMasterRepository.save(orderMaster);
        return orderDTO;
    }
}
```

说明：

- 查询商品、计算总价、扣库存仍为 TODO，订单金额暂写死为 `5`；
- 额外设置了 `createTime`/`updateTime`（教程原代码未设置；`order_master` 表两列非空，Hibernate 插入 `null` 会覆盖数据库默认值而报错）；
- 当前 `orderDetailRepository` 已注入但未使用，订单明细尚未入库；
- 返回的 `orderDTO` 未回填 `orderId`，控制器取到的 `orderId` 为 `null`。

## 5. KeyUtil 主键工具

```java
public class KeyUtil {
    /**
     * 生成唯一的主键
     * 格式: 时间+随机数
     */
    public static synchronized String genUniqueKey() {
        Random random = new Random();
        Integer number = random.nextInt(900000) + 100000;

        return System.currentTimeMillis() + String.valueOf(number);
    }
}
```

## 6. OrderController 与配套类

### 6.1 OrderController

文件：`src/main/java/com/imooc/order/controller/OrderController.java`

```java
@RestController
@RequestMapping("/order")
@Slf4j
public class OrderController {

    @Autowired
    private OrderService orderService;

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
}
```

### 6.2 OrderForm

文件：`src/main/java/com/imooc/order/form/OrderForm.java`

字段 `name`、`phone`、`address`、`openid`、`items` 均为 `String`，使用 `@NotEmpty(message = "...")` 校验必填（`items` 为购物车 JSON 字符串）。

### 6.3 OrderForm2OrderDTOConverter

文件：`src/main/java/com/imooc/order/converter/OrderForm2OrderDTOConverter.java`

- `convert(OrderForm)`：将 `name`/`phone`/`address`/`openid` 映射到 `OrderDTO` 的 `buyer*` 字段；
- 使用 Gson 将 `items` 解析为 `List<OrderDetail>`（`TypeToken` 保留泛型）；
- 解析异常时记录日志并抛出 `OrderException(ResultEnum.PARAM_ERROR)`。

### 6.4 OrderException

```java
public class OrderException extends RuntimeException {
    private Integer code;

    public OrderException(Integer code, String message) { ... }
    public OrderException(ResultEnum resultEnum) { ... }
}
```

### 6.5 VO / ResultVOUtil

- `VO/ResultVO.java`：泛型响应对象 `code`、`msg`、`data`；
- `utils/ResultVOUtil.java`：`success(Object)` 构造 `code=0`、`msg="成功"` 的成功响应。

## 7. pom.xml 新增依赖

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-validation</artifactId>
</dependency>

<dependency>
    <groupId>com.google.code.gson</groupId>
    <artifactId>gson</artifactId>
</dependency>
```

- `spring-boot-starter-validation`：提供 `@Valid` 与 Hibernate Validator（Spring Boot 2.4 Web 不再内置）；
- `gson`：转换器解析 `items` JSON 使用。

## 8. 验证

- `mvn compile`：编译通过。

## 9. 后续待办与注意点

- 补充 `OrderServiceImpl.create()` 中商品查询、总价计算、扣库存（调用 `product` 服务）；
- 保存 `OrderDetail` 明细并生成 `detailId`；
- 将生成的 `orderId` 回填到返回的 `OrderDTO`，使接口返回真实订单号；
- 增加全局异常处理器将 `OrderException` 转为统一 `ResultVO`；
- 为 `create()` 增加 `@Transactional`；
- 详细分层分析与风险清单见 `../doc/OrderController_create分析.md`。
