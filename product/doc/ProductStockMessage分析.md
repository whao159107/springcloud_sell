# Product 扣库存与消息发送分析

> 所属模块：`product`（`product-server`）
> 功能：接收扣库存请求，更新商品库存后发送 `productInfo` 消息到 RabbitMQ，通知订单服务刷新 Redis 库存缓存
> 对应视频：第 7 章 消息和异步 · 7-6 ~ 7-8（含 7-9/7-10 理论分析）
> 相关文档：[Product 接入 Config Client 与 MQ 发送说明](../docs/guide/use-config-client-mq.md) | [Order 消息与异步配置刷新分析](../../order/doc/OrderMessageFlow分析.md)

---

## 1. 概述

- 函数定位：`HTTP POST /product/decreaseStock` → `ProductController.decreaseStock(#97-100)` → `ProductService.decreaseStock(#29)` → `ProductServiceImpl.decreaseStock(#46-57)` → `decreaseStockProcess(#59-82)`（校验、更新库存 `ProductInfoRepository.save`）→ `BeanUtils.copyProperties` 转 `ProductInfoOutput` 列表 → `JsonUtil.toJson` → `AmqpTemplate.convertAndSend("productInfo", json)` → RabbitMQ → order `ProductInfoReceiver` → Redis `product_stock_<productId>`。
- 入口信息：
  - Controller 类路径：`com.imooc.product.controller.ProductController`，类级 `@RequestMapping("/product")`
  - 方法路径：`POST /product/decreaseStock`（`@PostMapping("/decreaseStock")`）
  - 请求参数：`@RequestBody List<DecreaseStockInput>`（`productId`、`productQuantity`）
  - 返回类型：`void`（HTTP 200，无响应体）
  - 服务端口：`8080`（`product/server/src/main/resources/application.yml`）
  - 配置来源：`bootstrap.yml` 接入 Config Client（`profile: dev`），`config-repo/product-dev.yml` 下发数据源、JPA、RabbitMQ、Eureka
- 核心区别：

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 同步 Feign 扣库存（第 5/6 章） | order 调 `productClient.decreaseStock`，商品服务同步减库存 | 实时性强、调用方立即知道失败 | 强耦合、超时/失败导致下单失败；订单服务受商品服务吞吐限制 |
| 视频最终方案：扣库存 + MQ 通知（本节） | 商品扣库存写库后发 `productInfo` 消息，order 消费更新 Redis | 订单服务与商品服务解耦；库存变更可广播给多个订阅方 | 依赖 RabbitMQ；DB 提交与发消息非原子；消息需幂等与顺序保证 |
| 消息体单个 `ProductInfoOutput`（7-6 初版） | 每次扣库存只发一件商品 | 结构简单 | 订单一次扣多个商品需发多条消息，消费端多次写 Redis |
| 消息体 `List<ProductInfoOutput>`（7-8 最终） | 扣减完成后组装列表一次性 JSON 发送 | 一次请求一条消息、减少网络往返 | 消息体变大；消费端需泛型反序列化；列表顺序仍不保证跨实例 |

- 调用链：

```text
HTTP POST /product/decreaseStock
  → ProductController.decreaseStock(List<DecreaseStockInput>)
  → ProductService.decreaseStock(List<DecreaseStockInput>)
  → ProductServiceImpl.decreaseStock()
       ├── decreaseStockProcess()（@Transactional，类内自调用）
       │      ├── ProductInfoRepository.findById(productId)
       │      ├── 不存在 → ProductException(PRODUCT_NOT_EXIST)
       │      ├── 库存 < 扣减量 → ProductException(PRODUCT_STOCK_ERROR)
       │      └── productInfo.setProductStock(result)
       │             ProductInfoRepository.save(productInfo)
       ├── productInfoList → List<ProductInfoOutput>（BeanUtils.copyProperties）
       └── amqpTemplate.convertAndSend("productInfo", JsonUtil.toJson(list))
  → RabbitMQ Queue productInfo
  → order ProductInfoReceiver.process()
  → Redis set product_stock_<productId> = productStock
```

- 命令示例：

```bash
curl -X POST http://localhost:8080/product/decreaseStock \
  -H "Content-Type: application/json" \
  -d '[{"productId":"157875196366160022","productQuantity":1}]'
```

- 限制条件：
  - 需启动 Eureka（8761）、Config Server（8081）、MySQL、RabbitMQ（5672），以及消费端 order（8082）与其 Redis（6379）；
  - product 父工程需升级到 Spring Boot 2.5.3，与 Spring Cloud 2020.0.6 及 Spring AMQP 兼容；
  - `config-repo/product-dev.yml` 需推送到远程 GitHub `master` 后 Config Server 才会下发；分支开发期间依赖本地 `application.yml` 兜底；
  - 扣库存接口无鉴权，仅用于课程演示；
  - `decreaseStockProcess()` 的 `@Transactional` 因同类自调用不会经代理生效，库存逐条 `save` 实际各自提交（见第 5 节）。

## 2. 主流程图

### 2.1 Product 扣库存与消息发送主流程

![Product 扣库存与消息发送流程](pic/ProductStockMQ.svg)

### 2.2 Product 库存消息分层调用架构

![Product 库存消息分层架构](pic/ProductStock_layered.svg)

图中实线表示同一服务内的分层调用，虚线表示对象转换、消息链路与数据库/Redis 交互。

## 3. 主要函数分析

> 说明：调用关系通过 `Read` 阅读源码梳理；`product-server` 为 Spring Boot Web 应用，本章涉及 Controller → Service 接口 → ServiceImpl → Repository → Entity 分层，之后通过 MQ 跨服务调用 order 的 `ProductInfoReceiver`。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `ProductController.decreaseStock()` | 是 | 展开分析 | HTTP 入口，转发 Service |
| `ProductService.decreaseStock()` | 是 | 展开分析（接口） | 声明扣库存方法 |
| `ProductServiceImpl.decreaseStock()` | 是 | 展开分析 | 调用扣库存并转换/发送 MQ 消息 |
| `ProductServiceImpl.decreaseStockProcess()` | 是 | 展开分析 | 校验商品、扣库存、写库 |
| `JsonUtil.toJson()` / `fromJson()` | 是 | 展开分析（跨模块） | 消息 JSON 序列化/反序列化 |
| `Order ProductInfoReceiver.process()` | 是 | 展开分析（跨模块引用） | 消费 `productInfo` 并写 Redis |
| `findUpAll()` / `findList()` | 否 | 汇总表格 | 查询方法，本次未改动 |
| `ProductInfoRepository.findById/save` | 否 | 汇总表格 | Spring Data JPA 派生/内置方法 |

### 3.1 ProductController.decreaseStock（97-100）

```java
@PostMapping("/decreaseStock")
public void decreaseStock(@RequestBody List<DecreaseStockInput> decreaseStockInputList) {
    productService.decreaseStock(decreaseStockInputList);
}
```

**要点**：

- **HTTP 入口**：类级 `@RequestMapping("/product")` + `@PostMapping("/decreaseStock")` → `POST /product/decreaseStock`。
- **请求体**：`List<DecreaseStockInput>`，每个元素包含 `productId`、`productQuantity`，由 Jackson 反序列化。
- **返回 void**：接口无响应体，调用方只看到 HTTP 200；实际扣减结果通过异常（4xx/5xx）或后续 MQ 消息体现。
- **无参数校验**：数量为空或负数未做校验，直接传入 Service 参与计算。

### 3.2 ProductService.decreaseStock（29）

文件：`product/server/src/main/java/com/imooc/product/service/ProductService.java:29`

```java
/**
 * 扣库存
 */
void decreaseStock(List<DecreaseStockInput> decreaseStockInputList);
```

**要点**：

- 接口只声明扣库存，不暴露消息细节；Controller 只依赖接口，符合分层调用规范。
- 实现类新增了 `decreaseStockProcess()`，但它不是接口方法，仅类内使用（由 `decreaseStock()` 调用）。

### 3.3 ProductServiceImpl.decreaseStock（46-57）

文件：`product/server/src/main/java/com/imooc/product/service/impl/ProductServiceImpl.java`

```java
@Override
public void decreaseStock(List<DecreaseStockInput> decreaseStockInputList) {
    List<ProductInfo> productInfoList = decreaseStockProcess(decreaseStockInputList);

    //发送mq消息
    List<ProductInfoOutput> productInfoOutputList = productInfoList.stream().map(e -> {
        ProductInfoOutput output = new ProductInfoOutput();
        BeanUtils.copyProperties(e, output);
        return output;
    }).collect(Collectors.toList());
    amqpTemplate.convertAndSend("productInfo", JsonUtil.toJson(productInfoOutputList));
}
```

**要点**：

- **先扣减后发消息**：先调用 `decreaseStockProcess` 完成数据库更新，再发送消息，体现“先落库再通知”的顺序。
- **Entity → DTO 转换**：`BeanUtils.copyProperties(e, output)` 把 `ProductInfo` 转为 `ProductInfoOutput`（字段同名：productId、productName、productPrice、productStock、productDescription、productIcon、productStatus、categoryType）。
- **列表转为 JSON**：`JsonUtil.toJson(productInfoOutputList)` 生成 JSON 数组字符串，作为消息体。
- **队列名硬编码**：`"productInfo"` 直接写在代码中；使用默认交换机（direct），routingKey 等于队列名，消费端通过 `@Queue("productInfo")` 声明同名队列。
- **无发送确认/异常处理**：`convertAndSend` 失败时抛异常给调用方，但此时数据库已更新，可能出现“库存已扣、消息未发”。

### 3.4 ProductServiceImpl.decreaseStockProcess（59-82）

```java
@Transactional
public List<ProductInfo> decreaseStockProcess(List<DecreaseStockInput> decreaseStockInputList) {
    List<ProductInfo> productInfoList = new ArrayList<>();
    for (DecreaseStockInput decreaseStockInput : decreaseStockInputList) {
        Optional<ProductInfo> productInfoOptional = productInfoRepository.findById(decreaseStockInput.getProductId());
        //判断商品是否存在
        if (!productInfoOptional.isPresent()) {
            throw new ProductException(ResultEnum.PRODUCT_NOT_EXIST);
        }

        ProductInfo productInfo = productInfoOptional.get();
        //库存是否足够
        Integer result = productInfo.getProductStock() - decreaseStockInput.getProductQuantity();
        if (result < 0) {
            throw new ProductException(ResultEnum.PRODUCT_STOCK_ERROR);
        }

        productInfo.setProductStock(result);
        productInfoRepository.save(productInfo);

        productInfoList.add(productInfo);
    }
    return productInfoList;
}
```

**要点**：

- **逐项校验**：先 `findById` 判断商品存在性，再判断剩余库存是否小于 0；分别抛出 `PRODUCT_NOT_EXIST`、`PRODUCT_STOCK_ERROR`。
- **更新并收集结果**：`setProductStock(result)` 后 `save(productInfo)`，并把更新后的实体加入列表返回，供外层组装消息体。
- **`@Transactional` 实际不生效**：`decreaseStockProcess()` 被同类 `decreaseStock()` 直接调用（`this.decreaseStockProcess(...)`），Spring AOP 无法拦截内部自调用，事务代理未生效；每条 `save` 独立提交，中途异常不会回滚已扣减的商品（例如列表第二个商品失败时第一个商品库存已被扣减）。这是视频 7-8 的遗留问题。
- **逐条查询**：循环内每次 `findById`，批量商品会产生 N 次查询（N+1 类问题）；可改为 `findAllById` 批量查询。
- **库存计算**：未校验 `productQuantity <= 0`，负数会导致库存反向增加。

#### 流程图

![Product 扣库存与消息发送流程](pic/ProductStockMQ.svg)

### 3.5 JsonUtil（product-common，13-64）

文件：`product/common/src/main/java/com/imooc/product/utils/JsonUtil.java`

```java
public class JsonUtil {

    private static ObjectMapper objectMapper = new ObjectMapper();

    public static Object fromJson(String string, Class classType) { ... }

    public static Object fromJson(String string, TypeReference typeReference) { ... }

    public static String toJson(Object object) { ... }

}
```

**要点**：

- **共享模块**：放在 `product-common` 中，product 与 order 均依赖该模块，避免重复实现；order 通过 `com.imooc.product.utils.JsonUtil` 导入使用。
- **泛型重载**：`fromJson(String, TypeReference)` 供 `List<ProductInfoOutput>` 这种泛型消息反序列化；仅 `Class` 版本会把列表元素解析成 `LinkedHashMap`。
- **静态 ObjectMapper**：全局单例，非线程安全问题由 Jackson 内部保证；未配置 `FAIL_ON_UNKNOWN_PROPERTIES`，字段不匹配时默认可能抛错。
- **异常吞掉返回 null**：`catch` 中只 `printStackTrace()` 返回 `null`，调用方（如 `ProductInfoReceiver`）直接使用会导致 NPE，且线上难以感知。

### 3.6 Order 侧 ProductInfoReceiver.process（跨模块引用）

文件：`order/server/src/main/java/com/imooc/order/message/ProductInfoReceiver.java:28-41`

```java
@RabbitListener(queuesToDeclare = @Queue("productInfo"))
public void process(String message) {
    List<ProductInfoOutput> productInfoOutputList = (List<ProductInfoOutput>) JsonUtil.fromJson(message,
            new TypeReference<List<ProductInfoOutput>>() {
            });
    log.info("从队列【{}】接收到消息：{}", "productInfo", productInfoOutputList);
    for (ProductInfoOutput productInfoOutput : productInfoOutputList) {
        stringRedisTemplate.opsForValue().set(
                String.format(PRODUCT_STOCK_TEMPLATE, productInfoOutput.getProductId()),
                String.valueOf(productInfoOutput.getProductStock()));
    }
}
```

**要点**：

- **跨服务消息契约**：发送端 `amqpTemplate.convertAndSend("productInfo", json)` 与消费端 `@Queue("productInfo")` 通过队列名 `productInfo` 对接，消息体为 `List<ProductInfoOutput>` JSON。
- **Redis 缓存更新**：key `product_stock_{productId}`，value 为最新库存；供后续订单服务异步扣库存时查询库存缓存。
- **一致性窗口**：商品 DB 已更新到 order 写入 Redis 之间存在延迟（消息异步消费）；若 Redis 写入失败，缓存与 DB 不一致且没有重试/补偿机制。

### 辅助组件

| 组件 / 方法 | 说明 |
|---|---|
| `ProductController.list()` / `listForOrder()` | 商品列表查询接口，本次未改动 |
| `ProductServiceImpl.findUpAll()` / `findList()`（36-44） | 查询在架商品/按 ID 列表查询，本次未改动 |
| `ProductInfoRepository` | Spring Data JPA，`findById`、`save`、`findByProductIdIn`、`findByProductStatus` |
| `ProductInfo` | 实体，`productStock` 为库存字段 |
| `ProductInfoOutput` / `DecreaseStockInput` | `product-common` 中跨服务 DTO |
| `AmqpTemplate` | Spring Boot 自动配置（`spring-boot-starter-amqp`），使用默认交换机 + routingKey=`productInfo` |
| `@Transactional` | Spring 声明式事务；本类因自调用未生效 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 扣库存与消息发送解耦 | 商品服务只负责写库 + 发布库存变更事件，不直接调用订单服务，符合 7-9 的异步扣库存方向 |
| 消息体使用共享 DTO | 使用 `product-common` 的 `ProductInfoOutput`，避免两端字段定义不一致 |
| 先写库后发消息 | `decreaseStockProcess` 成功后组装消息，避免通知到未落库的数据 |
| 消息体列表化（7-8） | 一次请求一条消息携带全部扣减商品的最新库存，减少消息数量 |
| Config Client 统一配置 | product 通过 Config Client 拉取数据源/JPA/RabbitMQ/Eureka，本地保留兜底配置 |
| JsonUtil 共享 | 序列化逻辑集中在 product-common，product/order 复用 |
| 异步消费刷新缓存 | order 消费 `productInfo` 消息维护 Redis 库存缓存，为后续订单异步扣减提供数据源 |

## 5. 已知问题 / 风险

- **`@Transactional` 自调用失效（重要）**：`decreaseStock()` 调用同类 `decreaseStockProcess()`，Spring AOP 代理不拦截内部调用，事务注解实际不生效；多商品扣库存时后一个校验失败，前一个商品库存已提交无法回滚，数据不一致。修复方式：将 `decreaseStockProcess` 拆到独立 Bean，或自注入代理、使用 `TransactionTemplate`。
- **写库与发消息非原子**：数据库更新成功后 `convertAndSend` 失败（RabbitMQ 不可用、序列化异常）会丢失库存变更消息，order 的 Redis 缓存停留在旧值；没有本地消息表/重试/补偿。
- **`JsonUtil` 吞异常返回 null**：序列化失败时 `toJson` 返回 `null`，`convertAndSend("productInfo", null)` 行为异常；反序列化失败返回 null，消费端遍历 NPE，消息反复重试。
- **缺少请求校验**：`DecreaseStockInput.productQuantity` 为 0 或负数时库存反而增加；`productId` 为空直接查库找不到抛异常；`productInfoList` 为空时仍会发送空数组消息。
- **逐条查询/保存**：循环中重复 `findById`、`save`，未批量查询，商品数量多时性能差；且每条 `save` 可能触发多次 SQL。
- **消息无幂等与顺序约束**：同一商品先后两条消息若乱序到达，order 会用旧库存覆盖 Redis 新库存；重复消息只是覆盖值，若后续加入扣减操作则必须幂等。
- **队列声明依赖消费者**：`productInfo` 队列由 order 的 `@RabbitListener(queuesToDeclare = @Queue("productInfo"))` 声明；若 order 未启动，product 发送的消息在默认交换机下无队列会丢失（无队列绑定时 RabbitMQ 会丢弃消息）。
- **配置仓库未推送时降级**：`config-repo/product-dev.yml` 在分支尚未合并/push 到远程 `master` 前不会下发，product 实际使用本地 `application.yml`；需注意两处配置长期保持一致。
- **视频代码遗留**：`ProductServiceImpl` 在 7-8 曾出现重复方法名导致编译问题（视频中现场修复），本项目已整理为单一 `decreaseStock` + `decreaseStockProcess`。

## 6. 建议改进方向

1. 修复事务自调用：把 `decreaseStockProcess` 抽成独立 `@Service`（如 `ProductStockService`）或使用 `TransactionTemplate`，确保多商品扣减要么全部成功、要么全部回滚；并改为先批量 `findAllById` 再统一校验、`saveAll`。
2. 实现可靠消息投递：使用本地消息表（DB 事务内写消息记录，定时任务/事务提交后发送并确认）或 RabbitMQ publisher confirms + 失败重试，保证“库存已扣”必能通知到 order。
3. 增加参数校验：`@Validated` 校验 `productQuantity > 0`、`productId` 非空；对不存在的商品与库存不足返回统一错误码（而非仅异常）。
4. `JsonUtil` 抛出异常或返回 `Optional`，并配置 `ObjectMapper` 的 `FAIL_ON_UNKNOWN_PROPERTIES=false`、统一日志记录；消费端增加判空与异常分类，失败消息进入死信队列。
5. 消息增加版本/时间戳字段（或使用 outbox 序号），order 消费时按版本判断后写入 Redis，解决乱序覆盖和重复消费问题。
6. 为 `productInfo` 队列设置明确声明（由生产端或配置类统一声明 durable 队列，或使用 topic exchange + 队列绑定），避免消费者未启动时消息直接丢失。
7. 统一配置来源：将 `product-dev.yml` 合并推送到远程 `master` 后移除本地 `application.yml` 中重复的数据源/RabbitMQ 配置，或通过 `spring.config.import` 明确本地与远程优先级。
8. 结合 7-9/7-10 的异步扣库存方案：订单服务下单时先读 Redis 库存预扣、写订单后发消息由商品服务最终扣减，配合对账与库存回补任务，形成完整的最终一致性链路。
