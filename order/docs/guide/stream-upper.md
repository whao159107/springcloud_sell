# Spring Cloud Stream 使用（上）

> 分支：`yibuxiaoxi_7.4`
> 对应课程：第 7 章 消息和异步 · 7-4 Spring Cloud Stream 的使用（上）
> 相关文档：[StreamReceiver（上）分析](../doc/StreamReceiver_upper分析.md)

## 1. 目标

在 order 服务中使用 Spring Cloud Stream 抽象收发消息，不再直接依赖 RabbitMQ 注解：

1. 引入 `spring-cloud-starter-stream-rabbit`；
2. 定义绑定接口 `StreamClient`（input / output）；
3. 编写 `StreamReceiver` 消费消息、`SendMessageController` 发送消息；
4. 在启动类上 `@EnableBinding(StreamClient.class)` 开启绑定。

## 2. 依赖与配置

### 2.1 order/server/pom.xml

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-stream-rabbit</artifactId>
</dependency>
```

版本由 Spring Cloud 2020.0.6 管理（视频中写的 `1.0.0.RELEASE` 不可用）。

### 2.2 bootstrap.yml 增加 Stream 绑定

```yaml
spring:
  cloud:
    stream:
      bindings:
        myMessage:
          group: order
```

`group: order` 表示消费组，Binder 会创建持久化队列 `myMessage.order`；不配置时为匿名的临时队列。

## 3. 代码

### 3.1 绑定接口 StreamClient

`order/server/src/main/java/com/imooc/order/message/StreamClient.java`

```java
public interface StreamClient {

    String INPUT = "myMessage";

    @Input(StreamClient.INPUT)
    SubscribableChannel input();

    @Output(StreamClient.INPUT)
    MessageChannel output();
}
```

### 3.2 接收端 StreamReceiver

`order/server/src/main/java/com/imooc/order/message/StreamReceiver.java`

```java
@Component
@Slf4j
public class StreamReceiver {

    @StreamListener(StreamClient.INPUT)
    public void process(Object message) {
        log.info("StreamReceiver: {}", message);
    }
}
```

### 3.3 发送入口 SendMessageController

`order/server/src/main/java/com/imooc/order/controller/SendMessageController.java`

```java
@RestController
@Slf4j
public class SendMessageController {

    @Autowired
    private StreamClient streamClient;

    @GetMapping("/sendMessage")
    public void process() {
        String message = "now " + new Date();
        streamClient.output().send(MessageBuilder.withPayload(message).build());
    }
}
```

### 3.4 启动类开启绑定

```java
@SpringBootApplication
@EnableFeignClients(basePackages = "com.imooc.product.client")
@EnableBinding(StreamClient.class)
public class OrderApplication {
```

## 4. 验证

```bash
curl http://localhost:8082/sendMessage
# order 日志：StreamReceiver: now ...
# RabbitMQ 管理台 Queues：myMessage.order（消费者 1）
```

## 5. 注意事项

- `@EnableBinding` / `@StreamListener` 在 Spring Cloud Stream 3.1.x 已标记 deprecated（推荐函数式 `Consumer`/`Supplier`），但视频写法仍可运行。
- 发送的是 `String`，使用默认序列化；下一节 7-5 将改为发送 `OrderDTO` 对象并配置 JSON content-type。
- `input` 与 `output` 共用 `myMessage` 绑定名，形成自发自收链路。
