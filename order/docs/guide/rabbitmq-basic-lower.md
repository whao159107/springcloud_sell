# RabbitMQ 基本使用（下）

> 分支：`yibuxiaoxi_7.3`
> 对应课程：第 7 章 消息和异步 · 7-3 RabbitMQ 的基本使用（下）
> 相关文档：[MqReceiver 绑定分析](../doc/MqReceiver_binding分析.md)

## 1. 目标

在 7-2 的基础上理解 RabbitMQ 交换机与路由键：

1. 使用 `@QueueBinding` 一次声明队列、交换机、路由键；
2. 声明 direct 类型交换机 `myOrder`，两个队列 `computerOrder` / `fruitOrder` 分别绑定 `computer` / `fruit`；
3. 通过测试类按路由键发送消息，验证只有匹配的队列收到消息。

## 2. 代码变更

### 2.1 MqReceiver 增加两个监听方法

文件：`order/server/src/main/java/com/imooc/order/message/MqReceiver.java`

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

- `@QueueBinding.value`：队列名；
- `@QueueBinding.exchange`：交换机名，`@Exchange` 未指定 `type` 时默认 direct；
- `@QueueBinding.key`：路由键（binding key）。

### 2.2 MqSenderTest 增加 sendOrder

```java
@Test
public void sendOrder() {
    amqpTemplate.convertAndSend("myOrder", "computer", "now: " + new Date());
}
```

三参数 `convertAndSend(exchange, routingKey, payload)`：消息发到 `myOrder` 交换机，按路由键 `computer` 路由，只会进入 `computerOrder` 队列。

## 3. 验证

```bash
# 启动 order 后首次运行会在 RabbitMQ 自动声明：
# Exchange: myOrder（direct）
# Queue: computerOrder  ← binding key: computer
# Queue: fruitOrder     ← binding key: fruit
# 运行 MqSenderTest.sendOrder()
# order 日志：processComputer: now: ...
# 管理台 Queues → fruitOrder 不会收到消息
```

也可以直接在管理台 `Exchanges → myOrder → Publish message` 填写 Routing key（`computer` 或 `fruit`）验证路由。

## 4. 注意事项

- `@Exchange` 默认类型为 direct；若要用 topic/fanout，需显式配置 `type = ExchangeTypes.TOPIC` / `FANOUT`。
- 交换机和队列的声明是幂等的，重复启动不会报错；但已存在的交换机类型不一致时会报 `PRECONDITION_FAILED`，需先在管理台删除旧资源。
- 演示资源（`myOrder`、`computerOrder`、`fruitOrder`）默认持久化，停止应用后仍保留。
