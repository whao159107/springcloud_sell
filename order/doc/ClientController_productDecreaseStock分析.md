# ClientController.productDecreaseStock 函数分析

> 所属类：`com.imooc.order.controller.ClientController`
> 功能：order 服务对外提供 `GET /productDecreaseStock`，通过 Feign 客户端 `ProductClient.decreaseStock()` 向 product 服务扣减指定商品库存，返回 `"ok"`
> 相关文档：[ClientController.getProductList 分析](ClientController_getProductList分析.md) | [ProductController.decreaseStock 分析](../../product/doc/ProductController_decreaseStock分析.md)

---

## 1. 概述

- 函数定位：`HTTP GET /productDecreaseStock` → `ClientController.productDecreaseStock()` → `ProductClient.decreaseStock()`（Feign 动态代理）→ 远程 `product` 服务 `POST /product/decreaseStock` → `ProductController.decreaseStock()` → `ProductService.decreaseStock()` → `ProductServiceImpl.decreaseStock()`
- 入口信息：
  - Controller 类路径：`com.imooc.order.controller.ClientController`（无类级 `@RequestMapping`）
  - 方法路径：`GET /productDecreaseStock`（`@GetMapping("/productDecreaseStock")`）
  - 请求参数：无（扣减明细在方法内写死）
  - 返回类型：`String`，固定返回 `"ok"`
  - Feign 客户端：`com.imooc.order.client.ProductClient#decreaseStock(@RequestBody List<CartDTO> cartDTOList)`，`@PostMapping("/product/decreaseStock")`
  - 请求 DTO：`com.imooc.order.dto.CartDTO`（已有无参构造器与全参构造器）
- 核心区别：与类似方案的对比表

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 现有方案：Feign 传 `List<CartDTO>` 扣库存 | 构造 `new CartDTO("164103465734242707", 2)`，Feign 以 POST + JSON 数组调用 product | 与商品查询接口一致的声明式调用；演示带业务 DTO 请求体的远程调用 | 参数写死；无返回值校验；失败无降级；仅联调验证用途 |
| 本地直接改数据库 | order 服务直接读写 `product_info` 表 | 无需远程调用 | 破坏服务边界与数据库归属，微服务架构下不可取 |
| 使用 RestTemplate 手动序列化 | 拼接 JSON 调用 `/product/decreaseStock` | 不依赖 Feign | 代码冗余，服务发现与序列化需自行处理 |
| 下单流程内统一编排 | `OrderServiceImpl` 下单时调用商品服务查商品、扣库存、落库 | 完整业务流程，已打通（详见 [OrderServiceImpl.create 分析](OrderServiceImpl_create分析.md)） | 本接口仅用于单独验证扣库存 Feign 调用 |

- 调用链：`ClientController.productDecreaseStock(#40-44)` → `ProductClient.decreaseStock(#25-26)` → Feign 代理与 LoadBalancer → `POST /product/decreaseStock` → `ProductController.decreaseStock(#89-92)` → `ProductService.decreaseStock(#29)` → `ProductServiceImpl.decreaseStock(#36-55)` → `ProductInfoRepository.findById()` / `save()`
- 命令示例：

```bash
curl http://localhost:8082/productDecreaseStock
# ok
```

- 限制条件：
  - `order` 服务监听 `8082`，需先启动 Eureka（`8761`）与本地 MySQL；
  - `product` 服务需已注册到 Eureka，且数据库存在商品 `164103465734242707` 且库存不少于 2，否则 product 侧抛 `ProductException` 并返回 500；
  - product 侧 `decreaseStock` 未定义全局异常处理，业务失败表现为 HTTP 500，Feign 会抛 `FeignException`，本方法未捕获，order 侧同样返回 500；
  - 扣减成功时 order 侧固定返回 `"ok"`，响应中不包含扣减结果；
  - 多次调用会重复扣减库存，无幂等控制。

## 2. 主流程图

### 2.1 ClientController.productDecreaseStock 主流程

![ClientController.productDecreaseStock 主流程](pic/ClientController_productDecreaseStock.svg)

## 3. 主要函数分析

> 说明：`order` 模块未建立 `.codegraph` 索引，调用关系通过 `Read` 阅读源码梳理。本接口在 order 侧涉及 Controller 与 Feign 客户端接口，跨服务调用 product 的 Controller → Service → Repository。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `ClientController.productDecreaseStock()` | 是 | 展开分析 | HTTP 入口，构造购物车明细并调用 Feign 扣库存 |
| `ProductClient.decreaseStock()` | 是 | 展开分析 | Feign 接口方法，声明服务名、POST 路径与请求体 |
| `CartDTO`（order 侧 DTO） | 是 | 展开分析（说明） | 构造请求体，需无参构造器供 Jackson 序列化/反序列化 |
| `ProductController.decreaseStock()`（product 模块） | 是 | 展开分析（跨服务说明） | 远程被调用方入口，按明细扣库存 |
| `ProductServiceImpl.decreaseStock()` | 否 | 汇总表格（跨服务） | product 侧核心实现：循环校验与扣减，详见对应分析文档 |
| `Arrays.asList()` | 否 | 汇总表格 | JDK 工具方法，构造单元素列表 |

### 3.1 ClientController.productDecreaseStock（40-44）

所属类 `com.imooc.order.controller.ClientController`（19-45）：`@RestController`、`@Slf4j`；注入 Feign 客户端 `ProductClient`（22-23）。

```java
@GetMapping("/productDecreaseStock")
public String productDecreaseStock() {
    productClient.decreaseStock(Arrays.asList(new CartDTO("164103465734242707", 2)));
    return "ok";
}
```

**要点**：

- **入口映射**：方法级 `@GetMapping("/productDecreaseStock")`，无类级前缀，完整路径 `/productDecreaseStock`。
- **写死的扣减明细**：`new CartDTO("164103465734242707", 2)` 表示对商品 `164103465734242707` 扣减 2 件，用于联调验证，未从请求参数获取。
- **Feign 无返回值调用**：`productClient.decreaseStock(...)` 返回 `void`，方法不接收远程结果，直接返回 `"ok"`；远程失败会抛异常而中断。
- **无异常处理**：`FeignException`（包括 product 返回 500 时的包装异常）未捕获，order 侧返回 500。
- **无日志**：与 `getProductList` 不同，本方法没有打印调用结果日志，仅能通过 product 侧数据库或日志确认扣减。

### 3.2 ProductClient.decreaseStock（25-26）

所属接口 `com.imooc.order.client.ProductClient`（16-27）：`@FeignClient(name = "product")`。

```java
@PostMapping("/product/decreaseStock")
void decreaseStock(@RequestBody List<CartDTO> cartDTOList);
```

**要点**：

- **路径组成**：`/product/decreaseStock` 包含 product 侧类级 `@RequestMapping("/product")` + 方法级 `@PostMapping("/decreaseStock")`。
- **POST + 请求体**：`@RequestBody List<CartDTO>` 序列化为 JSON 数组，与 product 侧 `@RequestBody List<CartDTO>` 对应；使用 POST 符合携带请求体语义。
- **返回类型 `void`**：Feign 不解析响应体，仅根据 HTTP 状态判定成功；product 接口成功时无响应体，匹配。
- **服务名解析**：`@FeignClient(name = "product")` 由 LoadBalancer 解析到 product 实例后发起请求。
- **路径注意**：视频教程中该注解写作 `@PostMapping("/decreaseStock")`，但本项目 `ProductController` 带 `/product` 类级前缀，因此必须写完整路径 `/product/decreaseStock`，否则 404。
- **契约耦合**：方法、路径、请求体 DTO 字段与返回类型需与 product 侧保持一致，`CartDTO` 在 order 侧单独维护。

### 3.3 CartDTO（order 侧 DTO，dto/CartDTO.java）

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

**要点**：

- **构造请求**：全参构造器用于 `new CartDTO("164103465734242707", 2)` 快速创建扣减项。
- **无参构造器**：`public CartDTO() {}` 保证 Jackson 序列化/反序列化（若 Feign 响应或日志中涉及）不报 `Cannot construct instance` 错误；product 侧视频中曾因缺少无参构造器出现该报错并补充。
- **字段对应**：`productId`、`productQuantity` 与 product 侧 `CartDTO` 字段一致，确保 JSON 结构匹配。

### 3.4 ProductController.decreaseStock（product 模块，跨服务引用，89-92）

product 模块 `com.imooc.product.controller.ProductController#decreaseStock` 接收 `@RequestBody List<CartDTO>` 并委托 `productService.decreaseStock(cartDTOList)`，详见 [ProductController.decreaseStock 分析](../../product/doc/ProductController_decreaseStock分析.md)。

### 辅助函数

| 函数 | 说明 |
|---|---|
| `Arrays.asList(T...)` | JDK 工具方法，生成单元素列表 |
| `ProductServiceImpl.decreaseStock` / `ProductInfoRepository.findById` / `save` | product 侧远程实现，详见 product 分析文档 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 扣库存 Feign 调用演示 | 验证 order → product 的带请求体 POST 远程调用及 `void` 返回处理 |
| POST 传请求体 | 两侧统一 `@PostMapping` + `@RequestBody`，避免 GET body 兼容性问题 |
| 远程 DTO 双端维护 | order 侧 `CartDTO` 与 product 侧字段一致，并都提供无参构造器 |
| 固定参数联调入口 | 写死商品 ID 与数量 2，用于验证扣库存链路，不属于正式下单流程 |
| 无返回值与幂等 | 成功返回 `"ok"`，重复调用会重复扣减库存 |

## 5. 已知问题 / 风险

- **参数硬编码与无幂等**：每次访问都会对固定商品扣减 2 件库存，重复刷新即可耗尽库存，无防重机制；仅适合联调。
- **异常未处理**：product 侧 `ProductException`（商品不存在/库存不足）表现为 500，Feign 抛 `FeignException`；order 侧未捕获，直接返回 500，无友好提示与降级。
- **无日志**：调用前后均无日志，排查问题只能依赖 product 侧日志或数据库。
- **返回无意义**：固定返回 `"ok"`，不返回是否真的扣减成功、扣减后库存等；未封装 `ResultVO`。
- **远程路径易错**：需写 `/product/decreaseStock`，与视频代码中的 `/decreaseStock` 不同；若路径填写错误会 404。
- **无并发/幂等控制**：与 product 侧问题叠加，并发或重复请求可能超卖或误扣。
- **DTO 契约漂移风险**：`CartDTO` 在 order 与 product 各自维护一份，字段修改需双端同步；缺字段或重命名会导致扣减数量为 `null` 并触发服务端 NPE。
- **仅用于单独验证**：正式下单流程已在 `OrderServiceImpl.create()` 中调用 `ProductClient.decreaseStock()`，本接口保留为手工联调入口。

## 6. 建议改进方向

1. 将扣减明细改为接口入参（如 `POST /productDecreaseStock` 接收 `List<CartDTO>`），校验非空。
2. 返回 `ResultVO` 或扣减结果（如成功标识、扣减后库存），而非固定 `"ok"`。
3. 增加日志记录请求明细与结果，便于排查。
4. 捕获 `FeignException` 或增加全局异常处理，将 product 返回的业务错误转换为统一响应；必要时配置降级。
5. 在 product 侧增加事务、参数校验与原子扣减后，order 侧配合做幂等控制（如订单号/请求号去重）。
6. 正式下单流程已在 `OrderServiceImpl.create()` 中整合查询商品、计算总价与扣库存，可清理或保留本联调接口。
7. 抽取公共 API/DTO 模块或统一字段约定，降低 `CartDTO` 双端漂移风险。
