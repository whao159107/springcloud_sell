# Order 消息与异步配置刷新分析

> 所属模块：`order`（`order-server`）
> 功能：通过 RabbitMQ 原生命令、Spring Cloud Stream 两种方式收发消息；消费商品服务发送的库存变更消息并缓存到 Redis
> 对应视频：第 7 章 消息和异步 · 7-2 ~ 7-8
> 相关文档：[RabbitMQ 与 Spring Cloud Stream 使用说明](../docs/guide/use-rabbitmq-and-stream.md) | [Product 扣库存消息分析](../../product/doc/ProductStockMessage分析.md)

---

## 1. 概述

- 函数定位：
  - RabbitMQ 原生：`MqSenderTest.send()/sendOrder()` → RabbitMQ（`myQueue` / `myOrder` 交换机）→ `MqReceiver.process()/processComputer()/processFruit()`
  - Spring Cloud Stream：`HTTP GET /sendMessage` → `SendMessageController.process(#22-27)` → `StreamClient.output()`（`myMessage`）→ Binder/RabbitMQ → `StreamReceiver.process(#22-28)` → `@SendTo(myMessage2)` → `StreamReceiver.process2(#30-33)`
  - 商品库存联动：product `ProductServiceImpl.decreaseStock()` → RabbitMQ `productInfo` 队列 → `ProductInfoReceiver.process(#28-41)` → Redis `product_stock_<productId>`
- 入口信息：
  - Stream 发送入口：`GET /sendMessage`（`SendMessageController`，order 端口 `8082`）
  - 消息消费入口：`@RabbitListener` / `@StreamListener` 监听的方法，无 HTTP 入参
  - 绑定声明：`OrderApplication` 上 `@EnableBinding(StreamClient.class)`（`OrderApplication.java:9-12`）
  - 配置：`order/server/src/main/resources/bootstrap.yml`（`spring.cloud.stream.bindings.myMessage.group=order`、`content-type=application/json`、`spring.rabbitmq.*`、`spring.redis.*`）
  - 文件：`order/server/src/main/java/com/imooc/order/message/` 下的 `MqReceiver`、`StreamClient`、`StreamReceiver`、`ProductInfoReceiver`
- 核心区别：

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| RabbitMQ 原生 `@RabbitListener` + `AmqpTemplate` | 直接声明队列/交换机/路由键并收发消息 | 概念直观、延迟低、声明式自动建队列 | 与具体 MQ 实现耦合；消息体需自行序列化/反序列化 |
| Spring Cloud Stream（本项目） | 面向 `StreamClient` 的 input/output 通道，由 Binder 屏蔽 MQ 细节 | 发送/接收代码不出现 MQ 概念；切换 binder 无需改业务代码；支持消费组与 content-type | 抽象较厚、问题定位链路长；`@EnableBinding`/`@StreamListener` 在 3.1.x 已废弃 |
| 视频旧版本 Stream 1.0 | `@EnableBinding` + `@StreamListener` + `group` | 与项目写法一致、可对照学习 | 依赖版本 `1.0.0.RELEASE` 不能照抄；反序列化需显式 `content-type` |
| 本项目适配（Stream 3.1.6） | 不写版本由 BOM 管理；保留注解式写法 | 编译运行已验证；与 6-5 Bus 依赖兼容 | 未来需迁移到函数式 `Consumer/Supplier` |

- 调用链：

```text
# 1) RabbitMQ 原生收发
MqSenderTest.send()            → AmqpTemplate.convertAndSend("myQueue", msg)
                               → 默认交换机 → myQueue → MqReceiver.process()
MqSenderTest.sendOrder()       → convertAndSend("myOrder", "computer", msg)
                               → 直连交换机 myOrder → computerOrder → MqReceiver.processComputer()

# 2) Spring Cloud Stream
GET /sendMessage               → SendMessageController.process()
                               → StreamClient.output().send(MessageBuilder.withPayload(orderDTO).build())
                               → Binder → myMessage → 队列 myMessage.order
                               → StreamReceiver.process(OrderDTO) [@SendTo(myMessage2)]
                               → myMessage2 → StreamReceiver.process2(String)

# 3) 商品库存消息
product decreaseStock()        → RabbitMQ productInfo 队列
                               → ProductInfoReceiver.process(String)
                               → JsonUtil.fromJson(..., TypeReference<List<ProductInfoOutput>>)
                               → StringRedisTemplate.set("product_stock_"+productId, stock)
```

- 命令示例：

```bash
# Stream 发送入口
curl http://localhost:8082/sendMessage

# 验证 RabbitMQ 队列
# 管理台 http://localhost:15672 → Queues：myQueue / computerOrder / fruitOrder / myMessage.order / productInfo
```

- 限制条件：
  - 需先启动 Eureka（8761）、Config Server（8081）、MySQL、RabbitMQ（5672）、Redis（6379）；
  - order 的 `bootstrap.yml` 设置 `fail-fast: true`，Config Server 未就绪时启动失败；
  - 文件位于 `order-server` 模块，需要 `spring-boot-starter-amqp`、`spring-cloud-starter-stream-rabbit`、`spring-boot-starter-data-redis`；
  - `myMessage` 绑定配置了 `group: order`，同一消费组的多实例竞争消费，只有一台收到消息；`myMessage2` 未配置 group，生成匿名队列；
  - `MqSenderTest` 是完整上下文测试，依赖外部服务；只验证队列可在 RabbitMQ 管理台手工投递；
  - product 的扣库存与 MQ 发送是“写库后发消息”的非原子操作，发送失败会丢失库存变更消息。

## 2. 主流程图

### 2.1 Order 消息收发全链路（RabbitMQ 原生 + Spring Cloud Stream）

![Order 消息收发全链路](pic/OrderMessageFlow.svg)

### 2.2 商品库存消息消费与 Redis 缓存流程

![Order 商品库存消息消费流程](pic/OrderProductStockFlow.svg)

图中实线表示消息投递与调用链，虚线表示可选路由或异常路径。

## 3. 主要函数分析

> 说明：本章通过 `Read` 阅读源码梳理调用关系；`order-server` 为 Spring Boot 应用，消息接收由注解驱动，无 Controller → Service → Repository 业务分层，仅 `SendMessageController` 为 HTTP 入口。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `MqReceiver.process(String)` | 是 | 展开分析 | `myQueue` 监听，自动声明队列 |
| `MqReceiver.processComputer(String)` | 是 | 展开分析 | `@QueueBinding` 绑定交换机/路由键 |
| `MqReceiver.processFruit(String)` | 是 | 展开分析 | 与 `processComputer` 对称的绑定声明 |
| `StreamClient`（绑定接口） | 是 | 展开分析 | 定义 input/input2/output 三个绑定 |
| `StreamReceiver.process(OrderDTO)` | 是 | 展开分析 | Stream 消费 + `@SendTo` 转发 |
| `StreamReceiver.process2(String)` | 是 | 展开分析 | 接收 `@SendTo` 转发结果 |
| `SendMessageController.process()` | 是 | 展开分析 | Stream 发送 HTTP 入口 |
| `ProductInfoReceiver.process(String)` | 是 | 展开分析 | 消费 `productInfo` 并写入 Redis |
| `OrderApplication`（`@EnableBinding`） | 是 | 展开分析 | 开启 Stream 绑定 |
| `MqSenderTest.send()` / `sendOrder()` | 否 | 汇总表格 | 测试发送方法，无业务分支 |
| `JsonUtil.fromJson/toJson` | 否 | 展开（跨模块说明） | 位于 product-common，消息 JSON 编解码 |

### 3.1 MqReceiver.process（18-21）

所属类 `com.imooc.order.message.MqReceiver`（14-38）：`@Component` + `@Slf4j`，使用 Spring AMQP 注解声明监听。

```java
@RabbitListener(queuesToDeclare = @Queue("myQueue"))
public void process(String message) {
    log.info("MqReceiver: {}", message);
}
```

**要点**：

- **自动声明队列**：`queuesToDeclare` 在连接 RabbitMQ 后自动声明 `myQueue`（不存在则创建），视频 7-2 初期需要手动在管理台建队列，改为注解后无需手工操作。
- **纯文本消息**：参数为 `String`，`AmqpTemplate.convertAndSend` 默认使用 `SimpleMessageConverter` 将字符串转为字节消息。
- **无业务处理**：仅打印日志，用于验证收发链路。

### 3.2 MqReceiver.processComputer（23-29）与 processFruit（31-37）

```java
@RabbitListener(bindings = @QueueBinding(
        value = @Queue("computerOrder"),
        exchange = @Exchange("myOrder"),
        key = "computer"))
public void processComputer(String message) {
    log.info("processComputer: {}", message);
}

@RabbitListener(bindings = @QueueBinding(
        value = @Queue("fruitOrder"),
        exchange = @Exchange("myOrder"),
        key = "fruit"))
public void processFruit(String message) {
    log.info("processFruit: {}", message);
}
```

**要点**：

- **声明式绑定三元组**：`@QueueBinding` 同时声明队列（`computerOrder` / `fruitOrder`）、交换机（`myOrder`）、路由键（`computer` / `fruit`）。
- **direct 路由**：`@Exchange("myOrder")` 未指定 type，`@Exchange` 默认 direct；发送 `routingKey=computer` 只会进 `computerOrder`，不会进 `fruitOrder`。
- **视频演示**：7-3 先通过管理台向 `myOrder` 交换机按路由键发送消息，再改为测试类发送；只有匹配路由键的消费者打印日志。

#### 流程图

![Order 消息收发全链路](pic/OrderMessageFlow.svg)

### 3.3 StreamClient（12-27）

文件：`order/server/src/main/java/com/imooc/order/message/StreamClient.java`

```java
public interface StreamClient {

    String INPUT = "myMessage";

    String INPUT2 = "myMessage2";

    @Input(StreamClient.INPUT)
    SubscribableChannel input();

    @Input(StreamClient.INPUT2)
    SubscribableChannel input2();

    @Output(StreamClient.INPUT)
    MessageChannel output();

}
```

**要点**：

- **绑定声明**：`@Input` 为消费通道（`SubscribableChannel`），`@Output` 为生产通道（`MessageChannel`），绑定的 logical name 即配置中 `spring.cloud.stream.bindings.<name>` 的 key。
- **INPUT 复用**：`input()` 与 `output()` 都绑定 `myMessage`，生产发送到 `myMessage`，消费端通过 `group: order` 订阅 `myMessage.order` 队列，实现自发自收。
- **INPUT2 单独消费**：`input2()` 绑定 `myMessage2`，用于演示 `@SendTo` 返回值的接收；未配置 group 时 Binder 生成匿名队列 `myMessage2.anonymous.xxx`。
- **常量集中**：避免 `@StreamListener`、`@SendTo`、`@Input`、`@Output` 各处手写字符串不一致。

### 3.4 StreamReceiver.process（22-28）与 process2（30-33）

```java
@StreamListener(StreamClient.INPUT)
@SendTo(StreamClient.INPUT2)
public String process(OrderDTO message) {
    log.info("StreamReceiver: {}", message);
    //发送mq消息
    return "received.";
}

@StreamListener(StreamClient.INPUT2)
public void process2(String message) {
    log.info("StreamReceiver2: {}", message);
}
```

**要点**：

- **对象反序列化**：方法参数直接声明 `OrderDTO`，依赖 `content-type: application/json` 把消息体按 JSON 转为 `OrderDTO`；缺少该配置时视频中出现 `Dispatcher has no subscribers` / 反序列化失败。
- **`@SendTo` 转发**：返回的 `String` 写入 `myMessage2` 通道，`process2` 收到 `received.`；演示一条消息经过处理后继续流转。
- **方法返回值与 void**：`process` 有返回值配合 `@SendTo` 使用；`process2` 为终端消费者，返回 `void`。
- **`@StreamListener` 已废弃**：Spring Cloud Stream 3.1.x 中仍可用，但官方推荐函数式绑定（`Consumer<OrderDTO>` 等）。

### 3.5 SendMessageController.process（22-27）

```java
@GetMapping("/sendMessage")
public void process() {
    OrderDTO orderDTO = new OrderDTO();
    orderDTO.setOrderId("123456");
    streamClient.output().send(MessageBuilder.withPayload(orderDTO).build());
}
```

**要点**：

- **HTTP 入口**：`GET /sendMessage`，order 端口 8082，无请求参数。
- **消息构造**：`MessageBuilder.withPayload(orderDTO).build()` 构造 Spring Message，`orderDTO` 中只设置 `orderId`。
- **发送方式**：`streamClient.output()` 是 Binder 创建的代理通道，`send` 后消息异步投递到 RabbitMQ。
- **无响应体**：返回 void，HTTP 200 不代表消费成功，需看 order 日志或队列状态。

### 3.6 ProductInfoReceiver.process（28-41）

```java
@RabbitListener(queuesToDeclare = @Queue("productInfo"))
public void process(String message) {
    //message => List<ProductInfoOutput>
    List<ProductInfoOutput> productInfoOutputList = (List<ProductInfoOutput>) JsonUtil.fromJson(message,
            new TypeReference<List<ProductInfoOutput>>() {
            });
    log.info("从队列【{}】接收到消息：{}", "productInfo", productInfoOutputList);

    //存储到redis中
    for (ProductInfoOutput productInfoOutput : productInfoOutputList) {
        stringRedisTemplate.opsForValue().set(
                String.format(PRODUCT_STOCK_TEMPLATE, productInfoOutput.getProductId()),
                String.valueOf(productInfoOutput.getProductStock()));
    }
}
```

**要点**：

- **队列约定**：监听 `productInfo` 队列，与 product 侧 `amqpTemplate.convertAndSend("productInfo", ...)` 的队列名一致。
- **泛型反序列化**：消息是 JSON 数组，使用 Jackson `TypeReference<List<ProductInfoOutput>>` 保留元素类型；普通 `Class` 反序列化会得到 `LinkedHashMap`。
- **Redis key 约定**：`PRODUCT_STOCK_TEMPLATE = "product_stock_%s"`（23 行），key 为 `product_stock_{productId}`，value 为库存数字字符串。
- **逐条写入**：循环内每条商品一次 `set`，非批量；中途异常会导致部分已写、部分未写。
- **空消息风险**：`JsonUtil.fromJson` 解析失败返回 `null`，随后 `for` 遍历空指针；consumer 抛异常后默认消息会重新入队（取决于容器 ack 策略）。

#### 流程图

![Order 商品库存消息消费流程](pic/OrderProductStockFlow.svg)

### 3.7 OrderApplication（9-12）

```java
@SpringBootApplication
@EnableFeignClients(basePackages = "com.imooc.product.client")
@EnableBinding(StreamClient.class)
public class OrderApplication {
```

**要点**：

- **开启绑定**：`@EnableBinding(StreamClient.class)` 注册 `StreamClient` 实现 Bean 并触发 Binder 创建 input/output 绑定；缺少该注解时 `@StreamListener` 不生效。
- **与 Feign 共存**：同项目同时使用 OpenFeign（HTTP 同步调用）与 Stream（异步消息），不冲突。

### 辅助组件

| 组件 / 配置 | 说明 |
|---|---|
| `spring-cloud-starter-stream-rabbit` | Stream 的 RabbitMQ Binder（版本由 Spring Cloud 2020.0.6 管理） |
| `spring-boot-starter-amqp` | 原生 `@RabbitListener` / `AmqpTemplate` 支持 |
| `spring-boot-starter-data-redis` | 提供 `StringRedisTemplate`，自动配置连接本机 6379 |
| `spring.cloud.stream.bindings.myMessage.group` | 消费组名 `order`，队列 `myMessage.order`，支持持久化与多实例竞争消费 |
| `spring.cloud.stream.bindings.myMessage.content-type` | `application/json`，保证 `OrderDTO` 对象的序列化与反序列化 |
| `MqSenderTest.send()`（测试） | `convertAndSend("myQueue", "now: " + new Date())` |
| `MqSenderTest.sendOrder()`（测试） | `convertAndSend("myOrder", "computer", "now: " + new Date())` |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 消费端使用注解声明队列与绑定 | `queuesToDeclare` / `@QueueBinding` 让应用启动自动建队列、交换机与绑定，免去管理台手工配置 |
| Stream 屏蔽 MQ 细节 | 业务代码只依赖 `StreamClient` 通道，不出现 `AmqpTemplate`、队列名；Binder 由配置驱动 |
| 消费组保证消息持久与竞争消费 | `group: order` 使队列为持久队列 `myMessage.order`，多实例部署时同一消息只被一个实例消费 |
| content-type 必须显式配置 | 发送对象消息时必须指定 `application/json`，否则反序列化失败或消息无法路由到订阅者 |
| 泛型消息使用 TypeReference | 消息体为 `List<ProductInfoOutput>`，反序列化必须保留泛型，否则读取字段时会类型转换异常 |
| 库存缓存由消息驱动更新 | product 扣库存成功后发消息，order 消费后刷新 Redis `product_stock_*`，为后续异步扣库存做准备 |
| 视频旧版本 API 保留 | 项目沿用 `@EnableBinding`/`@StreamListener` 便于对照视频；需知晓其已废弃 |

## 5. 已知问题 / 风险

- **`@EnableBinding` / `@StreamListener` 已废弃**：Spring Cloud Stream 3.1.x 标注 deprecated，后续升级到 4.x 会移除；当前虽可运行，但存在升级风险。
- **消息消费无幂等**：`ProductInfoReceiver` 重复收到同一批库存消息会重复覆盖 Redis 值；若消息乱序（先发后到 / 重试），可能把旧库存覆盖新库存。
- **局部更新与乱序覆盖**：Redis 写入是“整值覆盖”而非扣减，消息顺序依赖 RabbitMQ 单队列顺序；多 product 实例并发发送同一商品消息时顺序无保证。
- **解析失败返回 null 导致空指针**：`JsonUtil.fromJson` 捕获异常后仅 `printStackTrace()` 返回 `null`，`ProductInfoReceiver` 直接遍历会 NPE，消息可能被无限 requeue。
- **单条循环写 Redis**：逐条 `set` 不是原子批量操作；中途 Redis 异常会留下部分更新，需要补偿或重试。
- **消息格式强耦合 `product-common`**：消息体直接使用 `ProductInfoOutput` 的字段结构，product-common 变更字段需双方同步发布。
- **`MqSenderTest` 依赖完整运行环境**：运行测试需 Config Server / Eureka / MySQL / RabbitMQ / Redis 全部可用；`fail-fast: true` 下配置中心不可用会直接启动失败。
- **`myQueue` 等演示队列常驻**：`@Queue` 默认 durable=true，`@QueueBinding` 声明的队列/交换机在应用下线后仍保留，长期占用管理台；演示队列需手工清理。
- **profile 与端口差异**：本项目 order 使用 `dev` profile、端口 8082；访问时不要用视频的 8081。
- **配置中心远程依赖**：`bootstrap.yml` 中 `fail-fast: true`，且 `config-repo` 修改需推送远程 `master` 才能被 Config Server 读取（`product-dev.yml` 在分支尚未合并前不会下发）。

## 6. 建议改进方向

1. 将 Stream 代码迁移到函数式编程模型（`@Bean Consumer<OrderDTO>` / `Supplier`，`spring.cloud.stream.bindings.<name>-in-0`），移除已废弃的 `@EnableBinding` 与 `@StreamListener`。
2. `JsonUtil` 不要吞掉异常返回 `null`，改为抛出受检/运行时异常或返回 `Optional`；`ProductInfoReceiver` 增加判空与异常捕获，避免 NPE 引发无限重试。
3. 为库存消息增加消息 ID / 版本号（如扣减后的库存版本或时间戳），消费端在 Redis 中比较版本后再更新，解决重复消费与乱序覆盖问题。
4. 消息体改为批量写入或使用 Redis Pipeline/`multiSet`，减少网络往返；必要时记录消费失败消息到死信队列（DLX）人工处理。
5. 生产环境改用可靠的发布订阅配置：持久化队列、发送者确认（publisher confirms）、消费端手动 ack、死信队列与重试策略。
6. 整理演示用队列：`myQueue`、`computerOrder`、`fruitOrder`、`productInfo` 的 durable 属性按需设置，避免测试队列长期留存；为消息监听器配置独立的 `RabbitListenerContainerFactory`。
7. 结合 7-9/7-10 的异步扣库存设计，后续把 `OrderServiceImpl.create()` 中同步 Feign 调用 `productClient.decreaseStock` 改为“订单入库 → 发消息 → 商品异步扣库存”，并在 Redis 中按 `product_stock_<productId>` 预校验库存；需同步处理失败补偿与对账。
8. 在 `config-repo/order-dev.yml` 与本地 `bootstrap.yml` 中保持 rabbitmq/redis/stream 配置唯一来源，避免两处重复导致排查困难；配置变更经由配置中心 + Bus 动态刷新验证。
