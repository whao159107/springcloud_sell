# order 订单数据层（实体、仓储、枚举与测试）说明

> 分支：`order_4.9`

## 1. 概述

为 `order` 订单服务补充数据层代码与仓储测试：

| 文件 | 类型 | 说明 |
|---|---|---|
| `src/main/java/com/imooc/order/dataobject/OrderMaster.java` | 新增 | 订单主表 JPA 实体 |
| `src/main/java/com/imooc/order/dataobject/OrderDetail.java` | 新增 | 订单明细 JPA 实体 |
| `src/main/java/com/imooc/order/repository/OrderMasterRepository.java` | 新增 | 订单主表仓储接口 |
| `src/main/java/com/imooc/order/repository/OrderDetailRepository.java` | 新增 | 订单明细仓储接口 |
| `src/main/java/com/imooc/order/enums/OrderStatusEnum.java` | 新增 | 订单状态枚举 |
| `src/main/java/com/imooc/order/enums/PayStatusEnum.java` | 新增 | 支付状态枚举 |
| `src/main/java/com/imooc/order/enums/ResultEnum.java` | 新增 | 业务结果码枚举 |
| `src/test/java/com/imooc/order/repository/OrderMasterRepositoryTest.java` | 新增 | 订单主表保存测试 |
| `pom.xml` | 修改 | 补充 JUnit 4 与 `junit-vintage-engine` 测试依赖 |

## 2. OrderMaster 订单主表实体

文件：`src/main/java/com/imooc/order/dataobject/OrderMaster.java`

```java
@Data
@Entity
public class OrderMaster {

    /** 订单id. */
    @Id
    private String orderId;

    /** 买家名字. */
    private String buyerName;

    /** 买家手机号. */
    private String buyerPhone;

    /** 买家地址. */
    private String buyerAddress;

    /** 买家微信Openid. */
    private String buyerOpenid;

    /** 订单总金额. */
    private BigDecimal orderAmount;

    /** 订单状态, 默认为0新下单. */
    private Integer orderStatus;

    /** 支付状态, 默认为0未支付. */
    private Integer payStatus;

    /** 创建时间. */
    private Date createTime;

    /** 更新时间. */
    private Date updateTime;
}
```

要点：

- `@Entity` 默认映射表名 `order_master`，主键 `orderId`（`varchar(32)`）；
- `orderStatus` 取值见 `OrderStatusEnum`，`payStatus` 取值见 `PayStatusEnum`；
- 金额使用 `BigDecimal` 对应表字段 `decimal(8,2)`；
- 表中 `create_time`、`update_time` 为 `NOT NULL DEFAULT CURRENT_TIMESTAMP`，但 Hibernate 插入时会显式写入 `null`，保存前需赋值。

## 3. OrderDetail 订单明细实体

文件：`src/main/java/com/imooc/order/dataobject/OrderDetail.java`

```java
@Data
@Entity
public class OrderDetail {

    @Id
    private String detailId;

    /** 订单id. */
    private String orderId;

    /** 商品id. */
    private String productId;

    /** 商品名称. */
    private String productName;

    /** 商品单价. */
    private BigDecimal productPrice;

    /** 商品数量. */
    private Integer productQuantity;

    /** 商品小图. */
    private String productIcon;
}
```

要点：

- `@Entity` 默认映射表名 `order_detail`，主键 `detailId`；
- `orderId` 关联 `order_master.order_id`（当前无外键约束，仅逻辑关联）；
- 实体未映射表中 `create_time`/`update_time` 字段，插入时由数据库默认值自动填充。

## 4. 仓储接口

文件：`src/main/java/com/imooc/order/repository/OrderMasterRepository.java`

```java
public interface OrderMasterRepository extends JpaRepository<OrderMaster, String> {
}
```

文件：`src/main/java/com/imooc/order/repository/OrderDetailRepository.java`

```java
public interface OrderDetailRepository extends JpaRepository<OrderDetail, String> {
}
```

要点：

- 均继承 `JpaRepository<实体, String>`，主键类型与实体 `@Id` 字段对应；
- 当前仅使用 `JpaRepository` 提供的 `save`、`findById`、`findAll` 等基础方法，暂无自定义派生查询。

## 5. 枚举

文件：`src/main/java/com/imooc/order/enums/OrderStatusEnum.java`

```java
@Getter
public enum OrderStatusEnum {
    NEW(0, "新订单"),
    FINISHED(1, "完结"),
    CANCEL(2, "取消"),
    ;
    private Integer code;
    private String message;
    // 构造器略
}
```

文件：`src/main/java/com/imooc/order/enums/PayStatusEnum.java`

```java
@Getter
public enum PayStatusEnum {
    WAIT(0, "等待支付"),
    SUCCESS(1, "支付成功"),
    ;
    private Integer code;
    private String message;
    // 构造器略
}
```

文件：`src/main/java/com/imooc/order/enums/ResultEnum.java`

```java
@Getter
public enum ResultEnum {
    PARAM_ERROR(1, "参数错误"),
    CART_EMPTY(2, "购物车为空")
    ;
    private Integer code;
    private String message;
    // 构造器略
}
```

要点：

- `OrderStatusEnum`：订单状态码，0 新订单 / 1 完结 / 2 取消；
- `PayStatusEnum`：支付状态码，0 等待支付 / 1 支付成功；
- `ResultEnum`：业务错误码，1 参数错误 / 2 购物车为空，供后续接口异常处理使用。

## 6. OrderMasterRepositoryTest 测试

文件：`src/test/java/com/imooc/order/repository/OrderMasterRepositoryTest.java`

```java
@RunWith(SpringRunner.class)
@SpringBootTest
public class OrderMasterRepositoryTest {

    @Autowired
    private OrderMasterRepository orderMasterRepository;

    @Test
    public void testSave() {
        OrderMaster orderMaster = new OrderMaster();
        orderMaster.setOrderId("123456");
        orderMaster.setBuyerName("师兄");
        orderMaster.setBuyerPhone("1886131241241");
        orderMaster.setBuyerAddress("慕课网总部");
        orderMaster.setBuyerOpenid("1101110");
        orderMaster.setOrderAmount(new BigDecimal(2.5));
        orderMaster.setOrderStatus(OrderStatusEnum.NEW.getCode());
        orderMaster.setPayStatus(PayStatusEnum.WAIT.getCode());
        orderMaster.setCreateTime(new Date());
        orderMaster.setUpdateTime(new Date());

        OrderMaster result = orderMasterRepository.save(orderMaster);
        Assert.assertTrue(result != null);
    }
}
```

要点：

- 与教程截图相比有两处适配：
  - 使用 `@RunWith(SpringRunner.class)` + `@SpringBootTest`，与 `product` 模块测试写法一致（截图中的 `extends OrderApplicationTests` 不可行：其为包级私有类且无 Spring 测试注解，`@Component` 对测试无意义）；
  - 补充 `setCreateTime(new Date())`、`setUpdateTime(new Date())`，否则会因表字段 `create_time` 非空约束报 `Column 'create_time' cannot be null`；
- `pom.xml` 补充 JUnit 4 与 `junit-vintage-engine`，以支持 `org.junit.Test`、`@RunWith(SpringRunner.class)` 写法；
- 使用固定主键 `123456`，重复运行时 `save` 走 merge 更新同一条记录。

## 7. 运行前提与验证

前提：

- 本地 MySQL 已启动，`SpringCloud_Sell` 库存在，且 `order_master`、`order_detail` 表已建好；
- Eureka 服务端已启动（`8761`），测试上下文会注册到 Eureka。

验证：

- `mvn test-compile`：通过；
- `mvn test -Dtest=OrderMasterRepositoryTest`：通过，`Tests run: 1, Failures: 0, Errors: 0`。
