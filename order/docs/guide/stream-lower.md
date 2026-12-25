# Spring Cloud Stream 使用（下）

> 分支：`yibuxiaoxi_7.5`
> 对应课程：第 7 章 消息和异步 · 7-5 Spring Cloud Stream 的使用（下）
> 相关文档：[StreamReceiver（@SendTo）分析](../doc/StreamReceiver_sendTo分析.md)

## 1. 目标

在 7-4 基础上完成两件事：

1. 发送 `OrderDTO` 对象消息，通过 `content-type: application/json` 保证序列化/反序列化；
2. 使用 `@SendTo` 把处理结果转发到第二个通道 `myMessage2` 并由 `process2` 消费，演示消息链式处理。

## 2. 变更内容

### 2.1 bootstrap.yml 配置 JSON

```yaml
spring:
  cloud:
    stream:
      bindings:
        myMessage:
          group: order
          content-type: application/json
```

发送 `OrderDTO` 时 Binder 按 JSON 序列化；接收端按参数类型 `OrderDTO` 反序列化。视频中未配置时会出现消息无法被订阅或反序列化异常。

### 2.2 StreamClient 增加 INPUT2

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

### 2.3 StreamReceiver 转发消息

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

### 2.4 SendMessageController 发送 OrderDTO

```java
@GetMapping("/sendMessage")
public void process() {
    OrderDTO orderDTO = new OrderDTO();
    orderDTO.setOrderId("123456");
    streamClient.output().send(MessageBuilder.withPayload(orderDTO).build());
}
```

## 3. 验证

```bash
curl http://localhost:8082/sendMessage
# 日志：
# StreamReceiver: OrderDTO(orderId=123456, buyerName=null, ...)
# StreamReceiver2: received.
# RabbitMQ Queues：myMessage.order（持久化）、myMessage2.anonymous.xxx（匿名）
```

## 4. 注意事项

- `OrderDTO` 需要可被 Jackson 序列化/反序列化（有无参构造与 getter/setter；项目使用 Lombok `@Data`）。
- `myMessage2` 未配置 group，每次启动生成匿名队列；如需持久化可补充 `bindings.myMessage2.group`。
- `@SendTo` 的返回值由 Spring Messaging 发送到指定通道，`process2` 消费字符串结果。
- 视频中出现过 `Dispatcher has no subscribers` 报错，配置 `content-type: application/json` 并重启后恢复。
