# RabbitMQ 基本使用（上）

> 分支：`yibuxiaoxi_7.2`
> 对应课程：第 7 章 消息和异步 · 7-2 RabbitMQ 的基本使用（上）
> 相关文档：[MqReceiver.process 函数分析](../doc/MqReceiver_process分析.md)

## 1. 目标

为 `order` 服务接入 RabbitMQ：

1. 引入 `spring-boot-starter-amqp` 依赖；
2. 配置 RabbitMQ 连接信息；
3. 使用 `@RabbitListener` 监听 `myQueue` 队列；
4. 使用 `AmqpTemplate` 发送测试消息，验证收发链路。

## 2. 依赖与配置

### 2.1 order/server/pom.xml

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-amqp</artifactId>
</dependency>
```

版本由 Spring Boot 2.5.3 管理，不手写版本号。

### 2.2 order/server/src/main/resources/bootstrap.yml

```yaml
spring:
  rabbitmq:
    host: localhost
    port: 5672
    username: guest
    password: guest
```

本项目运行环境为 RabbitMQ 3.8.16（本机 `localhost:5672`，`guest/guest` 仅允许本机回环连接，开发环境可用）。`config-repo/order-dev.yml` 中也同步补充了相同配置。

## 3. 接收消息

文件：`order/server/src/main/java/com/imooc/order/message/MqReceiver.java`

```java
@Component
@Slf4j
public class MqReceiver {

    //1. @RabbitListener(queues = "myQueue")
    //2. 自动创建队列
    @RabbitListener(queuesToDeclare = @Queue("myQueue"))
    public void process(String message) {
        log.info("MqReceiver: {}", message);
    }

}
```

- 视频演示了两种监听写法：`@RabbitListener(queues = "myQueue")` 要求队列已存在；`@RabbitListener(queuesToDeclare = @Queue("myQueue"))` 在应用启动时由 Spring AMQP 自动声明队列，若不存在则创建。
- 该方法参数为 `String`，接收纯文本消息。

## 4. 发送消息测试

文件：`order/server/src/test/java/com/imooc/order/message/MqSenderTest.java`

```java
@RunWith(SpringRunner.class)
@SpringBootTest
public class MqSenderTest {

    @Autowired
    private AmqpTemplate amqpTemplate;

    @Test
    public void send() {
        amqpTemplate.convertAndSend("myQueue", "now: " + new Date());
    }
}
```

- `convertAndSend(routingKey, payload)` 两参数形式使用 RabbitMQ 默认交换机（direct），routingKey 即队列名 `myQueue`。
- 测试类启动完整 Spring 上下文（需要 Eureka、config、MySQL、RabbitMQ）。

## 5. 验证

```bash
# 1. 启动 RabbitMQ（本机已运行），打开管理台 http://localhost:15672（guest/guest）
# 2. 启动 order 服务（需 eurkea、config 已启动）
# 3. 运行 MqSenderTest.send()，或在 RabbitMQ 管理台 → Queues → myQueue → Publish message 发送消息
# 4. 观察 order 日志：
#    MqReceiver: now: Sun Feb 04 ...
# 5. 管理台 Queues 页 myQueue 的 Consumers 应为 1
```

## 6. 注意事项

- 队列名 `myQueue` 为演示用，默认 durable=true，应用停止后队列仍保留。
- 若 RabbitMQ 未启动，应用启动时绑定失败会打印连接异常；`guest` 账号仅允许 localhost 访问，跨机器/Docker 桥接网络需新建用户。
- 下一个分支 `yibuxiaoxi_7.3` 将使用 `@QueueBinding` 演示交换机与路由键。
