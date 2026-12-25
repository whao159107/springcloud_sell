# MqReceiver.processComputer / processFruit 绑定分析

> 所属类：`com.imooc.order.message.MqReceiver`
> 功能：通过 `@QueueBinding` 声明 `myOrder` direct 交换机及 `computerOrder`、`fruitOrder` 两个队列的绑定，按路由键消费消息
> 对应视频：第 7 章 消息和异步 · 7-3 RabbitMQ 的基本使用（下）
> 相关文档：[RabbitMQ 基本使用（下）](../docs/guide/rabbitmq-basic-lower.md)

---

## 1. 概述

- 函数定位：`MqSenderTest.sendOrder()` → `AmqpTemplate.convertAndSend("myOrder", "computer", msg)` → `myOrder` direct 交换机 → 按 routingKey 匹配 binding key → `computerOrder` → `MqReceiver.processComputer(String)`；`fruit` 路由键 → `fruitOrder` → `processFruit(String)`
- 入口信息：
  - 类路径：`com.imooc.order.message.MqReceiver`
  - 监听声明：`@RabbitListener(bindings = @QueueBinding(...))`（`MqReceiver.java:23-26`、`31-34`）
  - 方法：`processComputer(String)`（`MqReceiver.java:27-29`）、`processFruit(String)`（`35-37`）
  - 返回类型：`void`
- 核心区别：

| 方案 | 路由方式 | 优点 | 缺点 |
|---|---|---|---|
| 默认交换机 + 队列名（7-2） | routingKey = 队列名 | 简单直接 | 只能点对点，无法按规则路由到多队列 |
| direct 交换机 + `@QueueBinding`（本项目） | routingKey 精确匹配 binding key | 一条消息可按 key 投递到指定业务队列，扩展新队列只需加绑定 | 路由规则固定，key 变更需改代码/配置 |
| topic 交换机 | routingKey 支持通配符（`*.order`） | 灵活，适合多维度路由 | 需设计 key 规范，误匹配风险高 |
| fanout 交换机 | 广播到所有绑定队列 | 简单广播 | 无法按 key 过滤 |

- 调用链：`MqSenderTest.sendOrder()` → `myOrder` 交换机 → `computerOrder` 队列 → `processComputer()`；管理台或未演示的 `fruit` 路由键 → `fruitOrder` → `processFruit()`
- 命令示例：

```bash
# 运行 MqSenderTest.sendOrder()
# 管理台向 myOrder 交换机 publish，routing key = fruit 验证 processFruit
```

- 限制条件：队列与交换机在应用启动时声明；需 RabbitMQ 可用；`@Exchange` 默认 direct，若同名交换机已以其他类型存在会启动失败。

## 2. 主流程图

### 2.1 myOrder 交换机路由流程

![myOrder 交换机路由流程](pic/MqReceiver_binding.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `MqReceiver.processComputer(String)` | 是 | 展开分析 | 消费 `computerOrder` 队列 |
| `MqReceiver.processFruit(String)` | 是 | 展开分析 | 消费 `fruitOrder` 队列 |
| `MqSenderTest.sendOrder()` | 是 | 展开分析 | 按 routingKey 发送测试消息 |
| `@QueueBinding` 注解 | 否 | 汇总表格 | 声明式交换机/队列/绑定配置 |

### 3.1 MqReceiver.processComputer（23-29）与 processFruit（31-37）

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

- **绑定三元组**：队列名（`computerOrder` / `fruitOrder`）、交换机（`myOrder`）、路由键（`computer` / `fruit`）都在注解中声明，应用启动时由 `RabbitAdmin` 创建。
- **direct 精确匹配**：发送 routingKey=`computer` 只匹配 `computer` 绑定；发送 `fruit` 只匹配 `fruit`；不匹配任何绑定的消息会被交换机丢弃。
- **同交换机多队列**：两个队列共用 `myOrder` 交换机，演示按业务类型分流（电脑订单 vs 水果订单）。
- **与 7-2 的关系**：`myQueue` 方法保留，因此 `MqReceiver` 同时监听 3 个队列。

### 3.2 MqSenderTest.sendOrder（30-33）

```java
@Test
public void sendOrder() {
    amqpTemplate.convertAndSend("myOrder", "computer", "now: " + new Date());
}
```

**要点**：

- **三参数发送**：`exchange="myOrder"`、`routingKey="computer"`、payload 为时间字符串。
- **验证方法**：发送后 `processComputer` 日志出现，`processFruit` 不出现；将 routingKey 改为 `fruit` 后再验证另一个队列。

### 辅助组件

| 组件 | 说明 |
|---|---|
| `@Queue(value, durable, autoDelete, ...)` | 声明队列属性 |
| `@Exchange(value, type)` | 声明交换机，默认 direct |
| `@QueueBinding(value, exchange, key)` | 组合声明绑定关系 |
| `RabbitAdmin` | 应用启动时自动声明上述资源 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 交换机与路由键实现分流 | 同一交换机按不同 routingKey 路由到不同队列，便于业务隔离 |
| 注解声明资源 | `@QueueBinding` 将队列/交换机/绑定集中声明，避免手工配置漏配 |
| 演示队列保留 | `myQueue` 仍可独立收发，不影响新绑定 |

## 5. 已知问题 / 风险

- **交换机类型冲突**：若管理台已存在同名但类型不同的 `myOrder`，应用启动声明失败；需先清理旧资源。
- **消息丢弃**：direct 交换机下 routingKey 没有绑定会直接丢弃消息，无退化成队列的兜底。
- **重复日志无业务处理**：两个方法均只打印日志，未演示消息幂等/异常处理。
- **队列默认持久化**：演示资源长期保留，需手工清理。

## 6. 建议改进方向

1. 生产环境将交换机/队列声明集中到配置类或运维资源，避免注解分散；为交换机增加备选/死信交换机处理无法路由消息。
2. 根据业务使用 topic exchange（如 `order.computer.created`）支持更细粒度路由。
3. 为消息增加统一 DTO 与消费幂等键。
4. 清理演示队列，或为演示队列设置 `autoDelete = "true"` 减少残留。
