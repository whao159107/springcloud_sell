# StreamReceiver.process / process2（@SendTo）分析

> 所属类：`com.imooc.order.message.StreamReceiver`、`com.imooc.order.controller.SendMessageController`
> 功能：消费 `OrderDTO` JSON 消息，处理后将返回值转发到 `myMessage2` 通道并由 `process2` 消费
> 对应视频：第 7 章 消息和异步 · 7-5 Spring Cloud Stream 的使用（下）
> 相关文档：[Spring Cloud Stream 使用（下）](../docs/guide/stream-lower.md)

---

## 1. 概述

- 函数定位：`HTTP GET /sendMessage` → `SendMessageController.process()` → `streamClient.output().send(OrderDTO)` → Binder JSON 序列化 → `myMessage.order` → `StreamReceiver.process(OrderDTO)`（`@SendTo(INPUT2)` 返回 `"received."`）→ `myMessage2` → `StreamReceiver.process2(String)`
- 入口信息：
  - HTTP 入口：`GET /sendMessage`（order 8082）
  - 消费入口：`StreamReceiver.process(OrderDTO)`（`StreamReceiver.java:22-28`）、`process2(String)`（`30-33`）
  - 配置：`bootstrap.yml` → `spring.cloud.stream.bindings.myMessage.group=order`、`content-type=application/json`
  - 绑定：`StreamClient.INPUT="myMessage"`、`INPUT2="myMessage2"`
- 核心区别：

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 默认序列化发送 String（7-4） | 发送字符串，消费端 `Object` 接收 | 无需配置 | 无法传递结构化对象，跨端类型不安全 |
| JSON content-type + `OrderDTO`（本项目） | 配置 `content-type: application/json`，参数声明 `OrderDTO` | 结构化、可读、跨语言友好 | 需要 DTO 可序列化，配置缺失时反序列化失败 |
| `@SendTo` 转发 vs 再注入 output 手动发送 | 方法返回结果自动发送到指定通道 | 代码简洁，处理与转发解耦 | 返回值类型/通道需约定，发送异常不易感知 |

- 调用链：`SendMessageController.process()` → `StreamClient.output()` → Binder → `myMessage.order` → `StreamReceiver.process(OrderDTO)` → return `"received."` → `@SendTo` 发送到 `myMessage2` → `StreamReceiver.process2(String)` → `log.info("StreamReceiver2: {}", message)`
- 命令示例：

```bash
curl http://localhost:8082/sendMessage
# 日志：StreamReceiver: OrderDTO(orderId=123456, ...) / StreamReceiver2: received.
```

- 限制条件：需配置 `content-type: application/json`；`OrderDTO` 必须可 JSON 反序列化；`myMessage2` 未配 group 时为匿名临时队列。

## 2. 主流程图

### 2.1 OrderDTO 消息处理与 @SendTo 转发流程

![OrderDTO 消息处理与转发流程](pic/StreamReceiver_sendTo.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `StreamReceiver.process(OrderDTO)` | 是 | 展开分析 | JSON 反序列化 + 处理 + `@SendTo` |
| `StreamReceiver.process2(String)` | 是 | 展开分析 | 接收转发结果 |
| `SendMessageController.process()` | 是 | 展开分析 | 发送 OrderDTO |
| `StreamClient.input2()` | 是 | 展开分析 | `myMessage2` 输入通道 |
| `@SendTo` 注解 | 否 | 汇总表格 | 声明式返回值转发 |

### 3.1 StreamReceiver.process（22-28）

```java
@StreamListener(StreamClient.INPUT)
@SendTo(StreamClient.INPUT2)
public String process(OrderDTO message) {
    log.info("StreamReceiver: {}", message);
    //发送mq消息
    return "received.";
}
```

**要点**：

- **JSON 反序列化**：方法参数 `OrderDTO` 依赖 `content-type: application/json`；若缺少配置，Binder 用默认转换器无法构造 `OrderDTO`，视频中表现为 `Dispatcher has no subscribers`/转换异常。
- **`@SendTo` 转发**：返回值 `"received."` 由框架发送到 `myMessage2` 通道，无需手动调用 output。
- **返回值类型**：`String`，与 `process2` 的参数类型匹配。
- **无异常处理**：日志打印后直接返回；若 `message` 反序列化失败，消费失败由 Binder 默认错误处理。

### 3.2 StreamReceiver.process2（30-33）

```java
@StreamListener(StreamClient.INPUT2)
public void process2(String message) {
    log.info("StreamReceiver2: {}", message);
}
```

**要点**：

- **第二段消费**：订阅 `myMessage2`，日志输出 `StreamReceiver2: received.`。
- **匿名队列**：`myMessage2` 未配置 group，Binder 创建 `myMessage2.anonymous.xxx` 队列，应用停止即删除。
- **链路终点**：返回 `void`，不继续转发。

### 3.3 SendMessageController.process（22-27）

```java
@GetMapping("/sendMessage")
public void process() {
    OrderDTO orderDTO = new OrderDTO();
    orderDTO.setOrderId("123456");
    streamClient.output().send(MessageBuilder.withPayload(orderDTO).build());
}
```

**要点**：

- **对象消息**：构造 `OrderDTO` 仅设置 `orderId`，其余字段为 null。
- **序列化配置驱动**：同一个 `output()` 通道因 `content-type=application/json` 自动选用 JSON 消息转换器。
- **发送即返回**：HTTP 200 不代表两段消费均成功，需查日志。

### 辅助组件

| 组件 | 说明 |
|---|---|
| `@SendTo(StreamClient.INPUT2)` | 把监听方法返回值发送到指定通道 |
| `StreamClient.input2()` | `myMessage2` 输入通道，供第二段消费 |
| `content-type: application/json` | 消息内容类型，触发 Jackson 序列化/反序列化 |
| `OrderDTO` | 订单传输对象，需有无参构造与 getter/setter |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 对象消息必须配置 content-type | JSON 配置保证 `OrderDTO` 类型安全传输 |
| `@SendTo` 简化链式流转 | 处理结果直接转发，避免手动组装消息 |
| 两段通道分离 | `INPUT` 接收业务对象，`INPUT2` 接收处理结果字符串 |
| 消费组与匿名队列对照 | `myMessage` 有 group 持久化，`myMessage2` 无 group 临时队列 |

## 5. 已知问题 / 风险

- **`myMessage2` 匿名队列消息易丢**：应用重启后队列删除，未消费消息丢失；生产应配置 group。
- **缺少 content-type 即失败**：消息类型强依赖配置，配置遗漏时排错不直观。
- **`@StreamListener` 废弃**：3.1.x 标记 deprecated，未来版本需迁移函数式。
- **DTO 序列化约束**：`OrderDTO` 字段增减影响消息兼容性，无版本号/兼容字段。
- **无消费幂等与错误处理**：重复消息会重复打印；处理失败消息默认重试/丢弃无显式策略。

## 6. 建议改进方向

1. 为 `myMessage2` 配置 `group` 持久化队列，或明确其为演示用途。
2. 消息中加入消息 ID/版本号，消费端做幂等与兼容处理。
3. 迁移到函数式绑定并配置错误通道/死信队列。
4. 在发送接口返回消息 ID 或统一响应，便于定位两段消费结果。
