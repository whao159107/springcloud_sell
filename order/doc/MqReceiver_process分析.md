# MqReceiver.process 函数分析

> 所属类：`com.imooc.order.message.MqReceiver`
> 功能：监听 RabbitMQ `myQueue` 队列，打印收到的文本消息，验证 AMQP 收发链路
> 对应视频：第 7 章 消息和异步 · 7-2 RabbitMQ 的基本使用（上）
> 相关文档：[RabbitMQ 基本使用（上）](../docs/guide/rabbitmq-basic-upper.md)

---

## 1. 概述

- 函数定位：`MqSenderTest.send()` → `AmqpTemplate.convertAndSend("myQueue", msg)` → RabbitMQ 默认交换机 → `myQueue` → `MqReceiver.process(String)`
- 入口信息：
  - 类路径：`com.imooc.order.message.MqReceiver`（`@Component` + `@Slf4j`）
  - 监听声明：`@RabbitListener(queuesToDeclare = @Queue("myQueue"))`（`MqReceiver.java:20`）
  - 方法：`process(String message)`（`MqReceiver.java:21-23`）
  - 返回类型：`void`
  - 配置：`order/server/src/main/resources/bootstrap.yml` 的 `spring.rabbitmq.*`
- 核心区别：

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| `@RabbitListener(queues = "myQueue")` | 只监听已有队列 | 不主动创建资源，适合队列由运维统一声明 | 队列不存在时启动/监听报错 |
| `queuesToDeclare = @Queue("myQueue")`（本项目） | 启动时自动声明队列再监听 | 开发方便、自包含 | 队列属性（durable 等）由代码固定，应用下线后队列仍保留 |
| `AmqpTemplate` 发送 | `convertAndSend("myQueue", payload)` 走默认交换机 | 写法最简 | 队列名硬编码，无交换机/路由键演示 |

- 调用链：`MqSenderTest.send()` → `AmqpTemplate.convertAndSend("myQueue", "now: " + new Date())` → RabbitMQ 默认 direct 交换机（routingKey=`myQueue`）→ `myQueue` → `MqReceiver.process()` → `log.info("MqReceiver: {}", message)`
- 命令示例：

```bash
# 运行测试 MqSenderTest.send()，或管理台向 myQueue 发送消息
# order 日志：MqReceiver: now: ...
```

- 限制条件：
  - 需要 RabbitMQ 运行在 `localhost:5672` 且 order 应用上下文成功启动（依赖 Eureka、config、MySQL）；
  - 队列 `myQueue` 需存在（由本注解自动声明）；
  - 消息体按 `String` 接收，发送非字符串消息时 `SimpleMessageConverter` 会转成字符串或抛异常。

## 2. 主流程图

### 2.1 MqReceiver.process 消息接收流程

![MqReceiver.process 消息接收流程](pic/MqReceiver_process.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `MqReceiver.process(String)` | 是 | 展开分析 | 消息监听入口 |
| `MqSenderTest.send()` | 是 | 展开分析 | 测试发送端，与接收端成对 |
| `@RabbitListener(queuesToDeclare=...)` | 否 | 汇总表格 | 声明式监听配置 |

### 3.1 MqReceiver.process（20-23）

```java
@RabbitListener(queuesToDeclare = @Queue("myQueue"))
public void process(String message) {
    log.info("MqReceiver: {}", message);
}
```

**要点**：

- **自动声明队列**：`queuesToDeclare` 在建立连接后声明 `myQueue`（durable=true、非独占、不自动删除），避免管理台手工创建。
- **消息消费**：Spring AMQP 的 `SimpleMessageConverter` 把消息体转为 `String` 传给方法参数；无业务处理，仅打印日志。
- **无异常处理**：方法不抛异常即自动 ack；若日志或后续处理抛异常，默认策略会 requeue（本方法不会触发）。
- **无并发/顺序控制**：使用默认监听容器，单消费者消费；作为演示足够。

### 3.2 MqSenderTest.send（25-28）

```java
@Test
public void send() {
    amqpTemplate.convertAndSend("myQueue", "now: " + new Date());
}
```

**要点**：

- **默认交换机**：两参数 `convertAndSend` 等价于 `convertAndSend("", "myQueue", message)`，由 RabbitMQ 默认 direct 交换机按 routingKey 路由到同名队列。
- **消息内容**：当前时间字符串，用于区分每次发送。
- **测试开销**：`@SpringBootTest` 启动完整上下文，依赖外部服务可用；可改为单元测试 + 嵌入式 RabbitMQ 或直接管理台发送。

### 辅助组件

| 组件 | 说明 |
|---|---|
| `spring-boot-starter-amqp` | Spring AMQP / RabbitMQ 自动配置 |
| `RabbitAdmin` | Spring AMQP 内部组件，负责声明 `@Queue` 等资源 |
| `SimpleMessageConverter` | 默认消息转换器，`String` → 文本消息体 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 声明式监听 | `@RabbitListener` + `@Queue` 让队列声明与消费代码集中在一处 |
| 默认交换机路由 | routingKey 等于队列名即可直接投递到该队列 |
| 自动创建队列 | 开发期免手工配置管理台，保证“代码即资源” |
| 配置外置 | RabbitMQ 连接信息放在 `bootstrap.yml` / 配置中心，代码不写连接细节 |

## 5. 已知问题 / 风险

- **演示队列常驻**：`myQueue` 默认 durable，应用停止后仍存在，跨章节演示会残留多个队列。
- **无消费者时消息丢弃**：若使用默认交换机且队列不存在，消息直接被丢弃；本注解在消费者启动后才会声明队列。
- **无消息幂等/重试**：仅打印日志，无法体现生产环境的幂等与死信处理。
- **测试依赖外部环境**：`MqSenderTest` 依赖完整运行环境，CI 中无法直接运行。
- **guest 账号限制**：默认账号仅允许本机访问，多机部署需创建独立用户并配置权限。

## 6. 建议改进方向

1. 使用 `@Queue(value = "myQueue", durable = "true")` 显式声明队列属性；测试队列可设置 autoDelete。
2. 生产监听器增加异常处理、手动 ack、死信队列与重试配置。
3. 为消息增加统一 DTO 与消息 ID，消费端记录 traceId 并做幂等。
4. 将 `MqSenderTest` 改为可独立运行的测试（Testcontainers/嵌入式 RabbitMQ）或在 CI 中跳过集成测试。
