# RabbitMQ 与 Spring Cloud Stream 使用说明

> 分支：`yibuxiaoxi_7.1`
> 对应课程：第 7 章 消息和异步（7-1 ~ 7-10）
> 相关文档：[Product 配置中心与 MQ 使用说明](../../../product/docs/guide/use-config-client-mq.md) | [Order 消息流程分析](../OrderMessageFlow分析.md)

## 1. 视频清单与代码改动决策

| 视频 | 内容 | 是否修改工程代码 | 本项目落地内容 |
|---|---|---|---|
| 7-1 异步和消息 | 异步/MQ 应用场景理论（异步处理、日志、削峰、解耦） | 否 | 本文档理论摘要 |
| 7-2 RabbitMQ 的基本使用（上） | order 接入 `spring-boot-starter-amqp`，`@RabbitListener` 接收、`AmqpTemplate` 发送 | 是 | `MqReceiver`、`MqSenderTest`、依赖与配置 |
| 7-3 RabbitMQ 的基本使用（下） | `@QueueBinding` 声明 exchange/queue/key，direct 路由演示 | 是 | `MqReceiver` 增加 `processComputer` / `processFruit` |
| 7-4 Spring Cloud Stream 的使用（上） | `StreamClient`、`StreamReceiver`、`SendMessageController`、`@EnableBinding` | 是 | 新增 Stream 四件套与绑定配置 |
| 7-5 Spring Cloud Stream 的使用（下） | 发送 `OrderDTO`、`content-type: application/json`、`@SendTo` 与 `myMessage2` | 是 | `StreamReceiver.process/process2`、`StreamClient.INPUT2` |
| 7-6 商品和订单服务中使用 MQ（上） | product 接入 Config Client；product 扣库存后发 `productInfo` 消息；order 监听 | 是 | product 侧见 product 文档；order 新增 `ProductInfoReceiver` |
| 7-7 商品和订单服务中使用 MQ（中） | 安装 Redis、配置 Redis，order 消费消息写入 Redis | 是 | `ProductInfoReceiver` 解析并写 `product_stock_%s`；order Redis 依赖与配置 |
| 7-8 商品和订单服务中使用 MQ（下） | product 拆分事务方法并发送 `List<ProductInfoOutput>`；Redis 存入库存 | 是 | 消息体改为列表，`ProductInfoReceiver` 遍历写入 Redis；product 侧见 product 文档 |
| 7-9 异步扣库存分析（上） | 异步扣库存流程与可靠性分析（理论） | 否 | 本文档与 product 分析文档 |
| 7-10 异步扣库存分析（下） | 现有 `OrderServiceImpl.create` 代码走查与改造思路（理论） | 否 | 见 [Order 消息流程分析](../OrderMessageFlow分析.md) 第 6 节 |

## 2. 依赖与配置

### 2.1 order/server/pom.xml

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-amqp</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-stream-rabbit</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-redis</artifactId>
</dependency>
```

- 版本均由 Spring Boot 2.5.3 / Spring Cloud 2020.0.6 管理，**不手写版本号**（视频 7-4 中写的 `1.0.0.RELEASE` 与当前版本不兼容）。
- order 此前已因 6-5 引入 `spring-cloud-starter-bus-amqp`，这里显式补齐 RabbitMQ / Stream / Redis 依赖，便于第 7 章独立阅读与使用。

### 2.2 order/server/src/main/resources/bootstrap.yml

```yaml
spring:
  application:
    name: order
  cloud:
    config:
      fail-fast: true
      discovery:
        enabled: true
        service-id: config
      profile: dev
    stream:
      bindings:
        myMessage:
          group: order
          content-type: application/json
  rabbitmq:
    host: localhost
    port: 5672
    username: guest
    password: guest
  redis:
    host: localhost
    port: 6379
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
```

配置说明：

| 配置 | 作用 |
|---|---|
| `spring.rabbitmq.*` | 连接本机 RabbitMQ，默认账号 `guest/guest`（当前环境 RabbitMQ 3.8.16 可用） |
| `spring.redis.*` | 连接本机 Redis（默认 6379），供 `StringRedisTemplate` 写入库存 |
| `spring.cloud.stream.bindings.myMessage.group` | 消费组名 `order`，队列从匿名队列变为持久化队列 `myMessage.order`，重启不丢消息、多实例竞争消费 |
| `spring.cloud.stream.bindings.myMessage.content-type` | 指定消息体为 JSON；发送 `OrderDTO` 对象时 Binder 用 JSON 序列化，消费端按 `OrderDTO` 反序列化（视频 7-5 解决反序列化失败的关键配置） |

同样的 `rabbitmq` / `redis` 配置也补充在 `config-repo/order-dev.yml` 中，保持配置中心与本地引导配置一致。

## 3. RabbitMQ 基本使用（7-2 / 7-3）

### 3.1 接收消息 MqReceiver

文件：`order/server/src/main/java/com/imooc/order/message/MqReceiver.java`

```java
@Component
@Slf4j
public class MqReceiver {

    @RabbitListener(queuesToDeclare = @Queue("myQueue"))
    public void process(String message) {
        log.info("MqReceiver: {}", message);
    }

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
}
```

- `@RabbitListener(queuesToDeclare = @Queue("myQueue"))`：应用启动时若队列不存在就自动声明（视频 7-2 先在管理台手工建队列，后期改为自动声明）。
- `@QueueBinding`：一次性声明队列 + 交换机 + 绑定关系。`myOrder` 默认是 direct 交换机，路由键 `computer` / `fruit` 分别路由到 `computerOrder` / `fruitOrder` 队列。
- 无需手写 `RabbitAdmin` 配置，注解声明的队列/交换机在应用启动时由 Spring AMQP 自动创建。

### 3.2 发送消息测试 MqSenderTest

文件：`order/server/src/test/java/com/imooc/order/message/MqSenderTest.java`

```java
@RunWith(SpringRunner.class)
@SpringBootTest
@Slf4j
public class MqSenderTest {

    @Autowired
    private AmqpTemplate amqpTemplate;

    @Test
    public void send() {
        amqpTemplate.convertAndSend("myQueue", "now: " + new Date());
    }

    @Test
    public void sendOrder() {
        amqpTemplate.convertAndSend("myOrder", "computer", "now: " + new Date());
    }
}
```

- 单参数 `convertAndSend(routingKey, payload)` 走默认交换机（direct，routingKey 即队列名），直接把消息投到 `myQueue`。
- 三参数 `convertAndSend(exchange, routingKey, payload)` 投到 `myOrder` 交换机，按 `computer` 路由到 `computerOrder`。
- 测试类启动完整 Spring 上下文，需要 Eureka / config / MySQL / RabbitMQ / Redis 可用；只想验证发送逻辑时可只运行 `send()`。

### 3.3 验证

```bash
# 运行 MqSenderTest.send() / sendOrder()，或在 RabbitMQ 管理台向 myQueue 发送消息
# 管理台：http://localhost:15672（guest/guest）
# Queues 页应看到 myQueue、computerOrder、fruitOrder，且消费者均为 1
# order 控制台日志：
# MqReceiver: now: ...
# processComputer: now: ...
```

## 4. Spring Cloud Stream 使用（7-4 / 7-5）

### 4.1 绑定接口 StreamClient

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

- `@Input` 表示消费通道，`@Output` 表示生产通道，名称即 Binder 绑定名（默认 destination 同名）。
- `INPUT` 同时作为 input/output 的绑定名，配合 `group: order` 形成队列 `myMessage.order`；`INPUT2` 只有 input，用于演示 `@SendTo` 转发的接收端。

### 4.2 接收端 StreamReceiver

文件：`order/server/src/main/java/com/imooc/order/message/StreamReceiver.java`

```java
@Component
@Slf4j
public class StreamReceiver {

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
}
```

- `@StreamListener(INPUT)` 消费 `myMessage` 绑定；方法参数直接声明 `OrderDTO`，依赖 `content-type: application/json` 做 JSON 反序列化。
- `@SendTo(INPUT2)` 把返回值 `"received."` 发到 `myMessage2` 通道，由 `process2` 接收并打印，演示“接收 → 处理 → 转发”链路。
- 视频 7-5 中曾出现 `Dispatcher has no subscribers`，根因是发送对象未配置 JSON content-type 或绑定未生效；配置 `content-type: application/json` 后恢复正常。

### 4.3 发送入口 SendMessageController

文件：`order/server/src/main/java/com/imooc/order/controller/SendMessageController.java`

```java
@RestController
@Slf4j
public class SendMessageController {

    @Autowired
    private StreamClient streamClient;

    @GetMapping("/sendMessage")
    public void process() {
        OrderDTO orderDTO = new OrderDTO();
        orderDTO.setOrderId("123456");
        streamClient.output().send(MessageBuilder.withPayload(orderDTO).build());
    }
}
```

### 4.4 开启绑定 OrderApplication

文件：`order/server/src/main/java/com/imooc/order/OrderApplication.java:9-12`

```java
@SpringBootApplication
@EnableFeignClients(basePackages = "com.imooc.product.client")
@EnableBinding(StreamClient.class)
public class OrderApplication {
```

- `@EnableBinding(StreamClient.class)` 触发 Spring Cloud Stream 创建 `StreamClient` 代理 Bean，并创建 input/output 绑定。
- Spring Cloud Stream 3.1.x 已标记 `@EnableBinding` / `@StreamListener` 为 deprecated（推荐函数式 `Consumer`/`Supplier` Bean），但当前版本仍可用；本项目沿用视频写法便于对照学习。

### 4.5 验证

```bash
curl http://localhost:8082/sendMessage

# RabbitMQ 管理台 Queues 应出现 myMessage.order、myMessage2.anonymous.xxx
# order 日志：
# StreamReceiver: OrderDTO(orderId=123456, buyerName=null, ...)
# StreamReceiver2: received.
```

## 5. 商品与订单服务使用 MQ（7-6 ~ 7-8）

### 5.1 消息链路

```text
商品服务扣库存（product）
  → ProductServiceImpl.decreaseStock() 写库
  → AmqpTemplate.convertAndSend("productInfo", JsonUtil.toJson(List<ProductInfoOutput>))
  → RabbitMQ 队列 productInfo
  → order：ProductInfoReceiver.process(String)
  → JsonUtil.fromJson(message, new TypeReference<List<ProductInfoOutput>>() {})
  → StringRedisTemplate 写入 product_stock_<productId> = productStock
```

### 5.2 order 侧接收与缓存 ProductInfoReceiver

文件：`order/server/src/main/java/com/imooc/order/message/ProductInfoReceiver.java`

```java
@Slf4j
@Component
public class ProductInfoReceiver {

    private static final String PRODUCT_STOCK_TEMPLATE = "product_stock_%s";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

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
}
```

- 与 7-6 第一版（只接收单个 `ProductInfoOutput`）相比，最终消息体是 `List<ProductInfoOutput>`，使用 Jackson `TypeReference` 保留泛型。
- Redis key 约定：`product_stock_{productId}`，value 为剩余库存字符串；后续订单服务异步扣库存时可先从 Redis 读取库存。
- `JsonUtil` 位于共享模块 `product-common`（`com.imooc.product.utils.JsonUtil`），product 与 order 共用同一套序列化逻辑。

### 5.3 验证

```bash
# 1. 启动 Redis（视频用 docker run -d -p 6379:6379 redis:4.0.8；本机需已有 Redis 服务）
# 2. 启动 eurkea → config → order → product
# 3. 调用商品扣库存
curl -X POST http://localhost:8080/product/decreaseStock \
  -H "Content-Type: application/json" \
  -d '[{"productId":"157875196366160022","productQuantity":1}]'

# 4. order 日志应打印：
# 从队列【productInfo】接收到消息：[ProductInfoOutput(...)]
# 5. 查看 Redis：
# GET product_stock_157875196366160022 → 新库存值
```

## 6. 版本适配与注意事项

- **版本差异**：视频基于 Spring Boot 2.0.0.M3 / Spring Cloud Finchley，本项目基于 Spring Boot 2.5.3 / Spring Cloud 2020.0.6（order 已在 6-5 升级，product 本次一并升级到 2.5.3 以免 Spring Integration 的 `AmqpInboundChannelAdapter` 构造方法不兼容）。
- **Stream 依赖**：`spring-cloud-starter-stream-rabbit` 不写版本号，由 BOM 管理；视频中的 `1.0.0.RELEASE` 不可用。
- **Stream 注解**：`@EnableBinding` / `@StreamListener` 在 3.1.x 已废弃但仍可运行，学习阶段保留视频写法；生产建议迁到函数式编程模型。
- **profile 差异**：视频 order 使用 `profile: test`（`order-test.yml`，端口 8081），本项目使用 `profile: dev`（`order-dev.yml`，端口 8082）。
- **config-repo**：`config-repo/order-dev.yml`、`config-repo/product-dev.yml` 的修改需要推送到远程 GitHub 仓库 `master` 分支后 Config Server 才能读到；本地 `bootstrap.yml` 保留 rabbitmq/redis 配置，保证未推送前也能启动。
- **测试依赖外部环境**：`MqSenderTest` 启动完整上下文，需先启动 Eureka、config、MySQL、RabbitMQ、Redis；仅需验证排队时可在管理台手动投递消息到 `myQueue`。
- **本地 Redis 未启动的后果**：order 启动本身不因 Redis 失败而中断，但 `ProductInfoReceiver` 消费消息写 Redis 时会抛连接异常，消息被重新入队/反复重试。
