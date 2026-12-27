# Product 接入配置中心与 MQ 发送（上）

> 分支：`yibuxiaoxi_7.6`
> 对应课程：第 7 章 消息和异步 · 7-6 商品和订单服务中使用 MQ（上）
> 相关文档：[Product 扣库存与 MQ（上）分析](../doc/ProductStockMQ_upper分析.md)

## 1. 目标

1. 将 `product` 服务改造为 Config Client，从配置中心读取 `config-repo/product-dev.yml`；
2. 商品扣库存成功后通过 `AmqpTemplate` 向 `productInfo` 队列发送单条 `ProductInfoOutput` JSON 消息；
3. order 服务新增 `ProductInfoReceiver` 监听 `productInfo` 队列。

## 2. product 接入 Config Client

### 2.1 依赖

`product/pom.xml` 父工程 Spring Boot 升级为 `2.5.3`（与 order/config 对齐，避免后续 AMQP/Stream 版本冲突）。

`product/server/pom.xml` 新增：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-config-client</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-bootstrap</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-amqp</artifactId>
</dependency>
```

### 2.2 product/server/src/main/resources/bootstrap.yml

```yaml
spring:
  application:
    name: product
  cloud:
    config:
      fail-fast: false
      discovery:
        enabled: true
        service-id: config
      profile: dev
  rabbitmq:
    host: localhost
    port: 5672
    username: guest
    password: guest
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
```

- `service-id: config` 对应配置中心注册名（视频写作 `CONFIG`，统一为项目实际值）。
- `fail-fast: false` 允许远程 `product-dev.yml` 尚未推送时使用本地 `application.yml` 兜底启动。

### 2.3 配置仓库 config-repo/product-dev.yml

新增 `config-repo/product-dev.yml`，包含数据源、JPA、RabbitMQ、Eureka、日志配置。该文件需推送到远程 GitHub `master` 后 Config Server 才能下发。

## 3. product 扣库存后发送 MQ

`product/server/src/main/java/com/imooc/product/service/impl/ProductServiceImpl.java`

```java
@Autowired
private AmqpTemplate amqpTemplate;

@Override
public void decreaseStock(List<DecreaseStockInput> decreaseStockInputList) {
    for (DecreaseStockInput decreaseStockInput : decreaseStockInputList) {
        // ... 查询商品、校验库存、productInfoRepository.save(productInfo)

        //发送mq消息
        ProductInfoOutput productInfoOutput = new ProductInfoOutput();
        BeanUtils.copyProperties(productInfo, productInfoOutput);
        amqpTemplate.convertAndSend("productInfo", JsonUtil.toJson(productInfoOutput));
    }
}
```

- 7-6 版本在循环内每扣减一个商品发送一条 `ProductInfoOutput` 消息（7-8 将改为列表一次发送）。
- `product-common` 新增 `JsonUtil`（`toJson` + `fromJson(String, Class)`），并补充 `jackson-databind` 依赖。

## 4. order 监听 productInfo

`order/server/src/main/java/com/imooc/order/message/ProductInfoReceiver.java`

```java
@Slf4j
@Component
public class ProductInfoReceiver {

    @RabbitListener(queuesToDeclare = @Queue("productInfo"))
    public void process(String message) {
        //message => ProductInfoOutput
        log.info("从队列【{}】接收到消息：{}", "productInfo", message);
    }
}
```

本分支仅打印收到的原始消息，7-7 再解析为对象并写入 Redis。

## 5. 验证

```bash
# 启动 eurkea → config → order → product
curl -X POST http://localhost:8080/product/decreaseStock \
  -H "Content-Type: application/json" \
  -d '[{"productId":"157875196366160022","productQuantity":1}]'
# order 日志：从队列【productInfo】接收到消息：{...}
# RabbitMQ Queues：productInfo（消费者 1）
```

## 6. 注意事项

- `config-repo/product-dev.yml` 在分支未合并推送到 `master` 前不会下发，product 使用本地 `application.yml` 兜底。
- 写库与发消息非原子，`convertAndSend` 失败会丢失消息（分析文档第 5 节）。
- 消息为单个对象 JSON，order 侧暂不解析，7-7 改为对象并写 Redis。
