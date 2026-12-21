# ClientController.getProductList 函数分析

> 所属类：`com.imooc.order.controller.ClientController`
> 功能：order 服务对外提供 `GET /getProductList`，通过 Feign 客户端 `ProductClient.listForOrder()` 批量查询商品信息并打印日志，固定返回 `"ok"`
> 相关文档：[ClientController.getProductMsg 分析](ClientController_getProductMsg分析.md) | [ClientController.productDecreaseStock 分析](ClientController_productDecreaseStock分析.md) | [ProductController.listForOrder 分析](../../product/doc/ProductController_listForOrder分析.md)

---

## 1. 概述

- 函数定位：`HTTP GET /getProductList` → `ClientController.getProductList()` → `ProductClient.listForOrder()`（Feign 动态代理）→ 远程 `product` 服务 `POST /product/listForOrder` → `ProductController.listForOrder()` → `ProductService.findList()` → `ProductInfoRepository.findByProductIdIn()`
- 入口信息：
  - Controller 类路径：`com.imooc.order.controller.ClientController`（无类级 `@RequestMapping`）
  - 方法路径：`GET /getProductList`（`@GetMapping("/getProductList")`）
  - 请求参数：无（商品 ID 列表在方法内写死）
  - 返回类型：`String`，固定返回 `"ok"`，查询结果仅写入日志
  - Feign 客户端：`com.imooc.order.client.ProductClient#listForOrder(@RequestBody List<String> productIdList)`，`@PostMapping("/product/listForOrder")`
  - 接收 DTO：`com.imooc.order.dataobject.ProductInfo`
- 核心区别：与类似方案的对比表

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 现有方案：Feign 传 ID 列表批量查询 | `ProductClient.listForOrder(Arrays.asList("164103465734242707"))`，返回 `List<ProductInfo>` 后打日志 | 演示 Feign 带请求体 + 返回集合的反序列化；接口简洁 | 商品 ID 写死；无业务处理；返回固定 `"ok"` 不返回查询结果 |
| 逐个 ID 调用 `/msg` 或无 | 不适用于列表查询 | — | 无法获取商品详情 |
| 直接调用 `/product/list` 后过滤 | Feign 调全量列表接口 | 无需新接口 | 全量数据量大，且查不到下架商品 |
| 将查询结果返回给前端 | 返回 `List<ProductInfo>` 或 `ResultVO` | 调用方能直接看到数据 | 当前仅演示调用，返回固定字符串；正式订单流程应由 Service 使用结果 |

- 调用链：`ClientController.getProductList(#32-37)` → `ProductClient.listForOrder(#20-21)` → Feign 代理 → LoadBalancer 选 `product` 实例 → `POST /product/listForOrder` → `ProductController.listForOrder(#82-85)` → `ProductService.findList(#23)` → `ProductServiceImpl.findList(#27-30)` → `ProductInfoRepository.findByProductIdIn(#16)` → MySQL `product_info`
- 命令示例：

```bash
curl http://localhost:8082/getProductList
# ok
```

- 限制条件：
  - `order` 服务监听 `8082`，需先启动 Eureka（`8761`）与本地 MySQL；
  - `product` 服务需已注册到 Eureka 且运行在可访问地址；
  - product 侧接口为 `POST /product/listForOrder` 且用 `@RequestBody` 接收 JSON 数组，Feign 侧同样以 `@PostMapping` + `@RequestBody` 调用；
  - 商品 ID `164103465734242707` 固定写死，需数据库中真实存在才有查询结果（不存在时返回空列表）；
  - product 未启动或调用失败时抛 `FeignException` 等异常，方法未捕获，接口返回 500。

## 2. 主流程图

### 2.1 ClientController.getProductList 主流程

![ClientController.getProductList 主流程](pic/ClientController_getProductList.svg)

## 3. 主要函数分析

> 说明：`order` 模块未建立 `.codegraph` 索引，调用关系通过 `Read` 阅读源码梳理。本接口在 order 侧涉及 Controller 与 Feign 客户端接口，跨服务调用 product 的 Controller → Service → Repository。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `ClientController.getProductList()` | 是 | 展开分析 | HTTP 入口，调用 Feign 批量查询并记录日志 |
| `ProductClient.listForOrder()` | 是 | 展开分析 | Feign 接口方法，声明服务名、路径、请求体与集合返回值 |
| `ProductInfo`（order 侧 DTO） | 是 | 展开分析（说明） | 承接 Feign 响应 JSON 的反序列化对象 |
| `ProductController.listForOrder()`（product 模块） | 是 | 展开分析（跨服务说明） | 远程被调用方入口，按 ID 列表查询商品 |
| `ProductService.findList()` / `ProductServiceImpl.findList()` | 否 | 汇总表格（跨服务） | 远程服务内部实现，详见 product 侧分析文档 |
| `ProductInfoRepository.findByProductIdIn()` | 否 | 汇总表格（跨服务） | JPA 派生查询，详见 product 侧分析文档 |
| `Arrays.asList()` | 否 | 汇总表格 | JDK 工具方法，构造固定大小列表 |
| `Logger.info()` | 否 | 汇总表格 | Lombok `@Slf4j` 生成的 SLF4J 日志方法 |

### 3.1 ClientController.getProductList（32-37）

所属类 `com.imooc.order.controller.ClientController`（17-38）：`@RestController`、`@Slf4j`；注入 Feign 客户端 `ProductClient`（21-22）。

```java
@GetMapping("/getProductList")
public String getProductList() {
    List<ProductInfo> productInfoList = productClient.listForOrder(Arrays.asList("164103465734242707"));
    log.info("response={}", productInfoList);
    return "ok";
}
```

**要点**：

- **入口映射**：方法级 `@GetMapping("/getProductList")`，无类级前缀，完整路径 `/getProductList`。
- **固定商品 ID**：`Arrays.asList("164103465734242707")` 写死单个商品 ID，用于验证 Feign 带参数调用；没有从请求参数或数据库获取 ID。
- **Feign 集合返回**：`productClient.listForOrder(...)` 返回 `List<ProductInfo>`，Feign 将 product 响应 JSON 数组反序列化为 order 侧 `ProductInfo` 列表。
- **结果仅打日志**：`log.info("response={}", productInfoList)` 输出查询结果，依赖 `ProductInfo` 的 `@Data` 生成的 `toString()`。
- **固定返回 `"ok"`**：不向前端返回查询结果，也不封装 `ResultVO`，仅表示调用已执行（不代表查询到数据）。
- **无异常处理**：Feign 调用失败抛 `FeignException` 等异常，未捕获，返回 500。

### 3.2 ProductClient.listForOrder（20-21）

所属接口 `com.imooc.order.client.ProductClient`（14-22）：`@FeignClient(name = "product")`。

```java
@PostMapping("/product/listForOrder")
List<ProductInfo> listForOrder(@RequestBody List<String> productIdList);
```

**要点**：

- **路径组成**：`@FeignClient(name = "product")` 指定服务名；路径 `/product/listForOrder` 包含 product 侧 `ProductController` 的类级 `@RequestMapping("/product")` + 方法级 `@PostMapping("/listForOrder")`。
- **请求体**：`@RequestBody List<String> productIdList` 将参数序列化为 JSON 数组作为请求体发送。
- **POST + 请求体**：与 product 侧 `@PostMapping` 保持一致，`@RequestBody` 序列化为 JSON 数组发送。
- **集合返回类型**：`List<ProductInfo>` 要求 Feign 解码 JSON 数组；`order` 侧 `ProductInfo` 字段需与 product 返回字段匹配，否则字段为 `null`。
- **契约耦合**：URL 路径、HTTP 方法、请求体结构、返回字段均需与 product 侧手工同步，任一侧修改都不会在编译期报错。

### 3.3 ProductInfo（order 侧 DTO）

`order/src/main/java/com/imooc/order/dataobject/ProductInfo.java`：`@Data`，字段包括 `productId`、`productName`、`productPrice`（`BigDecimal`）、`productStock`、`productDescription`、`productIcon`、`productStatus`、`categoryType`、`createTime`、`updateTime`，与 product 侧实体字段一致，用于 Feign 响应反序列化；本类无 JPA 注解，不参与 order 模块的数据库映射。

### 3.4 ProductController.listForOrder（product 模块，跨服务引用，82-85）

product 模块 `com.imooc.product.controller.ProductController#listForOrder` 接收 `@RequestBody List<String>` 并调用 `productService.findList` 返回 `List<ProductInfo>`，详见 [ProductController.listForOrder 分析](../../product/doc/ProductController_listForOrder分析.md)。

### 辅助函数

| 函数 | 说明 |
|---|---|
| `Arrays.asList(String...)` | JDK 工具方法，生成单元素列表 |
| `Logger.info(String, Object)` | Lombok `@Slf4j` 生成，打印查询结果 |
| `ProductService.findList` / `ProductServiceImpl.findList` / `ProductInfoRepository.findByProductIdIn` | product 侧远程实现，详见对应分析文档 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| Feign 带参数与集合返回演示 | 在 `productMsg()` 无参调用基础上，演示请求体参数（`List<String>`）与集合响应（`List<ProductInfo>`）的声明式调用 |
| 跨服务 DTO 承接 | order 侧复制 `ProductInfo` 字段用于反序列化，是跨服务共享数据结构的常见做法 |
| 控制器仅做调用验证 | 查询结果只写日志，返回 `"ok"`，属于联调验证接口，尚未接入下单业务 |
| Feign 接口契约完整 | 路径、方法、请求体、返回类型均由注解声明，Controller 不感知 HTTP 细节 |
| 路径包含服务端类级前缀 | Feign 路径写成 `/product/listForOrder`，与 product 侧 `@RequestMapping("/product")` 对应 |

## 5. 已知问题 / 风险

- **商品 ID 硬编码**：`"164103465734242707"` 写死，数据库若无此商品会返回空列表，日志无法区分“商品不存在”与“调用成功”。
- **返回值无意义**：接口固定返回 `"ok"`，调用方无法获知查询结果或是否真的查到数据；且未封装 `ResultVO`，与其他接口风格不一致。
- **异常未处理**：无可用实例、Feign 调用失败、JSON 反序列化失败等异常均未捕获，直接返回 500，无降级与友好提示。
- **契约耦合与字段漂移**：`ProductClient` 的路径与方法需与 product 侧手工保持一致；order 侧 `ProductInfo` 若遗漏字段会静默为 `null`，编译期无法发现。
- **未配置超时**：依赖 Feign 默认超时配置，目标服务异常时可能长时间阻塞。
- **跨服务实体复制**：order 侧 `ProductInfo` 与 product 侧实体字段重复维护，后续字段变更需双端同步。

## 6. 建议改进方向

1. 两侧已统一使用 `@PostMapping` + `@RequestBody`；后续修改需保持双端同步。
2. 将商品 ID 列表改为接口入参（如 `@RequestBody List<String>` 或 `@RequestParam`），并校验非空。
3. 接口返回 `ResultVO<List<ProductInfo>>`，将查询结果返回给调用方，同时统一响应风格。
4. 增加异常处理（`FeignException` 捕获、`@ControllerAdvice`）与 Feign 超时/降级配置。
5. 抽取公共 API 模块或字段约定，统一维护 `ProductInfo` 契约，避免双端复制漂移。
6. 后续下单流程中，让 `OrderServiceImpl` 通过 `ProductClient.listForOrder()` 获取商品信息并计算订单总价，替换当前验证接口。
