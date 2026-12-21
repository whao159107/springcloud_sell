# ProductController.decreaseStock 函数分析

> 所属类：`com.imooc.product.controller.ProductController`
> 功能：接收商品 ID 与扣减数量列表，逐个校验商品是否存在、库存是否充足，扣减库存并保存，供订单服务（order 模块）通过 Feign 调用
> 相关文档：[文档索引](README.md) | [ClientController.productDecreaseStock 分析](../../order/doc/ClientController_productDecreaseStock分析.md) | [ProductController.listForOrder 分析](ProductController_listForOrder分析.md)

---

## 1. 概述

- 函数定位：`HTTP POST /product/decreaseStock` → `ProductController.decreaseStock()` → `ProductService.decreaseStock()` → `ProductServiceImpl.decreaseStock()` → `ProductInfoRepository.findById()` / `save()` → `ProductInfo`（`product_info` 表）
- 入口信息：
  - Controller 类路径：`com.imooc.product.controller.ProductController`，类映射 `@RequestMapping("/product")`
  - 方法路径：`POST /product/decreaseStock`（`@PostMapping("/decreaseStock")`）
  - 请求参数：JSON 数组 `@RequestBody List<CartDTO> cartDTOList`，`CartDTO` 含 `productId`、`productQuantity`
  - 返回类型：`void`，成功时 HTTP 200 无响应体
  - 相关类型：`com.imooc.product.dto.CartDTO`、`com.imooc.product.enums.ResultEnum`、`com.imooc.product.exception.ProductException`
- 核心区别：与类似方案的对比表

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 现有方案：循环 `findById` + 校验 + `save` | 遍历 `cartDTOList`，逐个查商品、判断存在与库存、扣减后 `save` | 逻辑清晰，能给出具体的业务错误码 | 逐条查询与保存（N+1）；无事务，部分成功无法回滚；并发下存在超卖风险 |
| 批量查询后统一校验再保存 | `findByProductIdIn` 一次查回，循环校验后再 `saveAll` | 减少查询次数 | 仍无并发控制与事务保证 |
| 条件更新 SQL（乐观/原子扣减） | `update product_info set product_stock = product_stock - ? where product_id = ? and product_stock >= ?` | 数据库原子扣减，天然防超卖 | 需手写 `@Modifying` 查询或原生 SQL，返回影响行数判断失败 |
| 引入事务 + 悲观锁 | `@Transactional` + `@Lock(PESSIMISTIC_WRITE)` 或乐观锁版本号 | 保证扣库存原子性，异常整体回滚 | 并发性能下降，需改实体与 Repository |

- 调用链：`ProductController.decreaseStock(#89-92)` → `ProductService.decreaseStock(#29)` → `ProductServiceImpl.decreaseStock(#36-55)` → `ProductInfoRepository.findById()` / `save()` → `ProductInfo` → MySQL `product_info`
- 命令示例：

```bash
curl -X POST http://localhost:8080/product/decreaseStock \
  -H "Content-Type: application/json" \
  -d '[{"productId":"164103465734242707","productQuantity":2}]'
```

- 限制条件：
  - 需先启动 `product` 服务（当前 `server.port: 8080`）与本地 MySQL；
  - 请求体必须为合法 JSON 数组，`CartDTO` 必须有无参构造器才能被 Jackson 反序列化；
  - 商品不存在抛 `ProductException(PRODUCT_NOT_EXIST)`，库存不足抛 `ProductException(PRODUCT_STOCK_ERROR)`，均未配置全局异常处理器，返回 HTTP 500；
  - 成功时无响应体（`void`），调用方只能依据 HTTP 状态判断成功；
  - 未限制或校验购买数量，仅按 `result = stock - quantity < 0` 判断库存不足。

## 2. 主流程图

### 2.1 ProductController.decreaseStock 主流程

![ProductController.decreaseStock 主流程](pic/ProductController_decreaseStock.svg)

### 2.2 分层调用架构

![ProductController.decreaseStock 分层调用](pic/ProductController_decreaseStock_layered.svg)

## 3. 主要函数分析

> 说明：`product` 模块未建立 `.codegraph` 索引，调用关系通过 `Read` 阅读源码梳理。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `ProductController.decreaseStock()` | 是 | 展开分析 | HTTP 入口，接收 `List<CartDTO>` 并转发 Service |
| `ProductService.decreaseStock()` | 是 | 展开分析（说明） | 服务接口声明，需与实现类分离说明 |
| `ProductServiceImpl.decreaseStock()` | 是 | 展开分析 | 含循环、存在性校验、库存校验、异常抛出与数据库写 |
| `ProductInfoRepository.findById()` / `save()` | 是 | 展开分析 | JPA 内置方法，执行查询与更新 |
| `CartDTO` | 是 | 展开分析（说明） | 请求体 DTO，需无参构造器支持反序列化 |
| `ResultEnum` / `ProductException` | 是 | 展开分析（说明） | 业务错误码与异常类型 |
| `ProductServiceTest.decreaseStock()` | 否 | 汇总表格 | 服务层测试调用 |
| `ProductApplication.main()` | 否 | 汇总表格 | Spring Boot 启动入口 |

### 3.1 ProductController.decreaseStock（89-92）

所属类 `com.imooc.product.controller.ProductController`（28-93）：`@RestController`、`@RequestMapping("/product")`，注入 `ProductService` 与 `CategoryService`。

```java
@PostMapping("/decreaseStock")
public void decreaseStock(@RequestBody List<CartDTO> cartDTOList) {
    productService.decreaseStock(cartDTOList);
}
```

**要点**：

- **入口映射**：类级 `@RequestMapping("/product")` + 方法级 `@PostMapping("/decreaseStock")` → `POST /product/decreaseStock`。
- **请求体绑定**：`@RequestBody List<CartDTO> cartDTOList` 由 Jackson 将 JSON 数组反序列化为 ` CartDTO` 列表；`CartDTO` 若无无参构造器会在反序列化阶段抛 `InvalidDefinitionException`（视频中 1080s 展示的报错）。
- **无参数校验**：未校验列表非空、`productId` 非空、`productQuantity` 为正数等。
- **直接转发 Service**：方法体仅调用 `productService.decreaseStock(cartDTOList)`，无返回值（`void`），成功时 HTTP 200 且响应体为空。
- **异常透传**：Service 抛出的 `ProductException` 为 `RuntimeException`，未在本方法或全局处理，由 Spring Boot 默认错误处理返回 500。

### 3.2 ProductService.decreaseStock（26-29）

```java
/**
 * 扣库存
 */
void decreaseStock(List<CartDTO> cartDTOList);
```

**要点**：

- **接口职责**：声明按购物车明细扣减库存的服务能力。
- **入参与返回**：入参 `List<CartDTO>`，返回 `void`；失败通过抛出 `ProductException` 表达。

### 3.3 ProductServiceImpl.decreaseStock（36-55）

所属类 `com.imooc.product.service.impl.ProductServiceImpl`（19-56）：`@Service`，字段注入 `ProductInfoRepository`。

```java
@Override
public void decreaseStock(List<CartDTO> cartDTOList) {
    for (CartDTO cartDTO : cartDTOList) {
        Optional<ProductInfo> productInfoOptional = productInfoRepository.findById(cartDTO.getProductId());
        //判断商品是否存在
        if (!productInfoOptional.isPresent()) {
            throw new ProductException(ResultEnum.PRODUCT_NOT_EXIST);
        }

        ProductInfo productInfo = productInfoOptional.get();
        //库存是否足够
        Integer result = productInfo.getProductStock() - cartDTO.getProductQuantity();
        if (result < 0) {
            throw new ProductException(ResultEnum.PRODUCT_STOCK_ERROR);
        }

        productInfo.setProductStock(result);
        productInfoRepository.save(productInfo);
    }
}
```

**要点**：

- **逐条遍历处理**：对 `cartDTOList` 中每个 `CartDTO` 依次查询商品、校验并保存，不合并批量操作。
- **商品存在性校验**：`productInfoRepository.findById(productId)` 返回 `Optional<ProductInfo>`；为空时抛 `ProductException(PRODUCT_NOT_EXIST)`（code=1，message="商品不存在"）。
- **库存充足性校验**：`result = productInfo.getProductStock() - cartDTO.getProductQuantity()`，`result < 0` 时抛 `ProductException(PRODUCT_STOCK_ERROR)`（code=2，message="库存有误"）。
- **写回数据库**：`productInfo.setProductStock(result)` 后调用 `productInfoRepository.save(productInfo)` 更新 `product_stock` 字段。
- **无事务注解**：方法未标注 `@Transactional`，循环中若第 N 条校验失败，前面已 `save` 的库存扣减不会回滚，存在部分扣减风险。
- **无并发控制**：先读后写（read-modify-write）无锁与版本号，并发请求可能覆盖库存（超卖）。
- **空指针风险**：若 `cartDTO.getProductQuantity()` 为 `null`，减法拆箱会抛 `NullPointerException`；若 `cartDTOList` 为 `null` 或空，`for` 循环分别抛 NPE 或直接成功返回。
- **负数/零数量未校验**：`productQuantity` 为负数时 `result` 反而变大，等于“加库存”。

### 3.4 ProductInfoRepository.findById / save（JpaRepository 内置）

**要点**：

- **`findById(String id)`**：按主键 `productId` 查询 `product_info`，SQL 等价 `select ... from product_info where product_id = ?`，返回 `Optional<ProductInfo>`。
- **`save(ProductInfo entity)`**：实体已存在时执行 `update product_info set ... where product_id = ?`，更新库存字段。
- **数据库 IO**：每个 `CartDTO` 产生一次查询和一次更新，列表长度为 N 时共 2N 次数据库交互。

### 3.5 CartDTO（product 侧请求 DTO，9-28）

```java
@Data
public class CartDTO {
    /** 商品id */
    private String productId;
    /** 商品数量 */
    private Integer productQuantity;

    public CartDTO() {
    }

    public CartDTO(String productId, Integer productQuantity) {
        this.productId = productId;
        this.productQuantity = productQuantity;
    }
}
```

**要点**：

- **字段映射**：`productId`、`productQuantity` 与 JSON 字段同名，由 Jackson 绑定。
- **无参构造器**：显式提供 `public CartDTO() {}`，满足 Jackson 反序列化要求；视频中因缺少无参构造器出现过 `Cannot construct instance of ... CartDTO (no Creators, like default construct, exist)` 报错。
- **全参构造器**：便于在测试或调用方代码中快速构造对象（`new CartDTO(id, quantity)`）。

### 3.6 ResultEnum / ProductException（9-25 / 9-22）

- **`ResultEnum`**：`@Getter` 枚举，包含 `PRODUCT_NOT_EXIST(1, "商品不存在")`、`PRODUCT_STOCK_ERROR(2, "库存有误")`，字段 `code`、`message`。
- **`ProductException`**：继承 `RuntimeException`，字段 `code`；提供 `(Integer code, String message)` 与 `(ResultEnum resultEnum)` 两个构造器，后者取枚举的 `message` 与 `code`；当前未提供 `getCode()`（无 `@Getter`），上层若需取错误码需补充。

### 辅助函数

| 函数 | 说明 |
|---|---|
| `ProductServiceTest.decreaseStock()` | 服务层测试：构造 `CartDTO("157875196366160022", 2)` 调用 `decreaseStock`，验证不抛异常 |
| `ProductApplication.main()` | Spring Boot 启动入口 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 扣库存接口按商品明细列表入参 | 对应订单服务下单时的购物车明细，支持一次扣减多个商品 |
| 业务校验通过异常表达 | 商品不存在、库存不足抛 `ProductException`，携带错误码与消息 |
| 无参构造器保证反序列化 | `CartDTO` 必须有无参构造器，Feign/Jackson 才能把 JSON 数组转为对象 |
| 分层完整 | Controller → Service 接口 → ServiceImpl → Repository → Entity |
| 当前未加事务与并发控制 | 以教程演示为主，实际下单场景需要补充 |

## 5. 已知问题 / 风险

- **缺少事务导致部分扣减**：`decreaseStock` 无 `@Transactional`，循环中第 N 条失败时前面已保存的库存不会回滚，订单失败但库存被扣。
- **并发超卖风险**：先 `findById` 再 `save` 的非原子操作，高并发下多个请求读到相同库存并覆盖写回，可能超卖。
- **无入参校验**：未校验 `cartDTOList` 非空、`productId` 非空、`productQuantity > 0`；`productQuantity` 为 `null` 会因自动拆箱抛 `NullPointerException`，为负数会反向增加库存。
- **异常无统一处理**：`ProductException` 未被全局异常处理器捕获，接口返回 Spring Boot 默认 500 错误（Whitelabel Error Page / JSON error），调用方无法从响应体获取业务错误码。
- **返回 `void` 信息不足**：成功时无响应体，Feign 调用方只能根据是否抛异常判断，无法获知扣减后的库存。
- **性能与 N+1**：循环内逐条 `findById` + `save`，商品数量多时数据库交互次数线性增长。
- **商品状态未校验**：未判断 `productStatus` 是否在架/下架，下架商品仍可被扣库存。
- **`ProductException` 无 getter**：`code` 字段无读取方法，后续若要转换为统一错误响应需补充 `@Getter` 或 getter 方法。
- **Feign 路径需注意**：当前 `ProductController` 类级映射为 `/product`，因此 Feign 侧必须请求 `/product/decreaseStock`；视频中 `ProductClient` 写作 `/decreaseStock`，若直接照搬会因路径不匹配而 404。

## 6. 建议改进方向

1. 在 `decreaseStock` 上增加 `@Transactional(rollbackFor = Exception.class)`，保证整批扣减原子性。
2. 增加参数校验：`cartDTOList` 非空、`productQuantity > 0`、`productId` 非空，可使用 `@Valid` 或手动判断并抛出明确异常。
3. 使用原子条件更新或乐观锁防超卖：如 `@Modifying @Query("update ProductInfo p set p.productStock = p.productStock - :quantity where p.productId = :id and p.productStock >= :quantity")` 并检查影响行数。
4. 增加全局异常处理（`@RestControllerAdvice`），将 `ProductException` 转为统一 `ResultVO` 错误响应（含 `code`、`message`）。
5. 为 `ProductException` 补充 `getCode()`（或 `@Getter`），便于上层读取业务错误码。
6. 批量处理优化：先 `findByProductIdIn` 一次查询，校验全部通过后再统一 `saveAll`，减少数据库往返。
7. 校验商品状态（仅允许在架商品扣减），并将扣减结果封装为返回对象（如扣减后库存或成功标识）。
