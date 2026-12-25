# StreamClient / StreamReceiver（上）分析

> 所属类：`com.imooc.order.message.StreamClient`、`com.imooc.order.message.StreamReceiver`、`com.imooc.order.controller.SendMessageController`
> 功能：使用 Spring Cloud Stream 的 `@Input` / `@Output` 绑定收发字符串消息
> 对应视频：第 7 章 消息和异步 · 7-4 Spring Cloud Stream 的使用（上）
> 相关文档：[Spring Cloud Stream 使用（上）](../docs/guide/stream-upper.md)

---

## 1. 概述

- 函数定位：`HTTP GET /sendMessage` → `SendMessageController.process()` → `StreamClient.output().send(...)` → Spring Cloud Stream Binder → RabbitMQ 队列 `myMessage.order` → `StreamReceiver.process(Object)` → `log.info`
- 入口信息：
  - HTTP：`GET /sendMessage`（order 8082）
  - 绑定：`StreamClient`（`@Input("myMessage")` / `@Output("myMessage")`）
  - 启动入口：`OrderApplication` 上 `@EnableBinding(StreamClient.class)`
  - 配置：`bootstrap.yml` 的 `spring.cloud.stream.bindings.myMessage.group=order`
- 核心区别：

| 方案 | 发送/接收方式 | 优点 | 缺点 |
|---|---|---|---|
| RabbitMQ 原生注解（7-2/7-3） | `AmqpTemplate` + `@RabbitListener` | 直观、无额外抽象 | 业务代码与 RabbitMQ 绑定，换 MQ 需改代码 |
| Spring Cloud Stream（本项目） | `StreamClient` 通道 + Binder | MQ 细节由 Binder 屏蔽，统一绑定配置，支持消费组 | 抽象层次多、排错链路长；旧注解 API 已废弃 |
| 函数式 Stream（新版推荐） | `Consumer`/`Supplier` Bean | 官方推荐方向 | 视频未演示，本项目沿用注解写法对照学习 |

- 调用链：`SendMessageController.process()` → `streamClient.output()`（`MessageChannel`）→ Binder 序列化 → `myMessage` → 队列 `myMessage.order` → `StreamReceiver.process(Object)`（`@StreamListener`）
- 命令示例：

```bash
curl http://localhost:8082/sendMessage
# 日志：StreamReceiver: now ...
```

- 限制条件：需 `spring-cloud-starter-stream-rabbit` 与 RabbitMQ；`@EnableBinding` 必须在启动类或配置类上声明；消费组配置决定队列名与持久性。

## 2. 主流程图

### 2.1 Stream 收发流程（上）

![Stream 收发流程（上）](pic/StreamReceiver_upper.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `StreamClient.input()/output()` | 是 | 展开分析 | 绑定接口定义 |
| `StreamReceiver.process(Object)` | 是 | 展开分析 | 消息消费入口 |
| `SendMessageController.process()` | 是 | 展开分析 | 消息发送 HTTP 入口 |
| `OrderApplication @EnableBinding` | 是 | 展开分析 | 开启 Stream 绑定 |
| `MessageBuilder.withPayload` | 否 | 汇总表格 | Spring Messaging 工具 |

### 3.1 StreamClient（12-24）

```java
public interface StreamClient {
    String INPUT = "myMessage";

    @Input(StreamClient.INPUT)
    SubscribableChannel input();

    @Output(StreamClient.INPUT)
    MessageChannel output();
}
```

**要点**：

- **输入/输出通道**：`@Input` 返回 `SubscribableChannel`（可订阅），`@Output` 返回 `MessageChannel`（可发送）；方法名即绑定的逻辑名称。
- **同名绑定**：input 与 output 都使用 `myMessage`，配合 `group: order` 形成 `myMessage.order` 队列；发送和消费在同一应用内完成自测。
- **代理实现**：接口本身无实现类，由 `@EnableBinding` 生成代理 Bean 并注入到容器。

### 3.2 StreamReceiver.process（16-19）

```java
@StreamListener(StreamClient.INPUT)
public void process(Object message) {
    log.info("StreamReceiver: {}", message);
}
```

**要点**：

- **监听绑定**：`@StreamListener` 订阅 `myMessage` 输入通道。
- **参数类型 `Object`**：本节发送字符串，Binder 反序列化为 `String` 后以 `Object` 接收；没有 content-type 配置，默认使用 Java 序列化/字节消息。
- **无返回值**：终端消费者，不触发转发。

### 3.3 SendMessageController.process（22-26）

```java
@GetMapping("/sendMessage")
public void process() {
    String message = "now " + new Date();
    streamClient.output().send(MessageBuilder.withPayload(message).build());
}
```

**要点**：

- **HTTP 触发**：`GET /sendMessage`，无参。
- **消息构造**：`MessageBuilder.withPayload(String)` 构造消息并发送到 `myMessage` 输出通道。
- **异步性**：接口返回 void，发送后即返回；需通过日志/队列验证消费结果。

### 3.4 OrderApplication @EnableBinding（9-12）

```java
@SpringBootApplication
@EnableFeignClients(basePackages = "com.imooc.product.client")
@EnableBinding(StreamClient.class)
public class OrderApplication {
```

**要点**：

- **绑定开关**：注册 `StreamClient` 代理并创建 input/output 绑定；缺少时 `@StreamListener` 不生效、`StreamClient` Bean 不存在。
- **废弃提示**：Spring Cloud Stream 3.1.x 中 `@EnableBinding` 已 deprecated，后续可改用函数式绑定。

### 辅助组件

| 组件 | 说明 |
|---|---|
| `spring-cloud-starter-stream-rabbit` | Stream RabbitMQ Binder |
| `MessageBuilder` | 构造 Spring `Message` 的工具类 |
| `spring.cloud.stream.bindings.myMessage.group` | 消费组 `order`，持久化队列 `myMessage.order` |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 业务代码不依赖 MQ 实现 | 只操作 `StreamClient` 通道，Binder 负责底层 RabbitMQ 交互 |
| 输入输出绑定分离 | 发送用 output、接收用 input，语义清晰 |
| 消费组配置 | `group: order` 让队列持久化并支持多实例竞争消费 |

## 5. 已知问题 / 风险

- **废弃 API**：`@EnableBinding` / `@StreamListener` 已 deprecated，未来版本可能移除。
- **消息类型弱约束**：`Object` 接收依赖默认序列化，跨语言/跨服务易出错；7-5 将改为 DTO + JSON content-type。
- **无异常处理/重试**：`process` 仅打印日志，异常处理未演示。
- **接口无响应体**：`/sendMessage` 返回 void，调用方无法得知消息是否消费成功。

## 6. 建议改进方向

1. 迁移到函数式绑定模型（`@Bean Consumer<...>`），避免废弃注解。
2. 明确消息 DTO 与 `content-type: application/json`（7-5 完成）。
3. 为发送接口返回统一结果或消息 ID，便于追踪。
4. 增加消费异常处理、重试与死信队列配置。
