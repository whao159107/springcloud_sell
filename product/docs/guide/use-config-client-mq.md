# Product 接入 Config Client 与 MQ 发送说明

> 分支：`yibuxiaoxi_7.1`
> 对应课程：第 7 章 消息和异步 · 7-6 ~ 7-8 商品和订单服务中使用 MQ
> 相关文档：[Order RabbitMQ 与 Stream 使用说明](../../../order/docs/guide/use-rabbitmq-and-stream.md) | [Product 扣库存消息分析](../ProductStockMessage分析.md)

## 1. 变更概述

本节完成三件事：

1. `product` 服务接入 Config Client，通过 Eureka 发现配置中心 `config`，读取 `config-repo/product-dev.yml`（数据源、JPA、RabbitMQ、Eureka 等）；
2. 商品扣库存成功后发送 RabbitMQ 消息，消息体为 `List<ProductInfoOutput>` 的 JSON；
3. 拆分扣库存的事务方法与消息发送逻辑，并新增公共 `JsonUtil` 供 product / order 共用。

## 2. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `product/pom.xml` | 修改 | 父工程 Spring Boot `2.4.2` → `2.5.3`（与 order / config 对齐，避免 Spring Integration AMQP 版本冲突） |
| `product/common/pom.xml` | 修改 | 新增 `jackson-databind` 依赖（供 `JsonUtil` 使用） |
| `product/common/src/main/java/com/imooc/product/utils/JsonUtil.java` | 新增 | JSON 序列化/反序列化工具（含 `TypeReference` 泛型重载） |
| `product/server/pom.xml` | 修改 | 新增 `spring-cloud-config-client`、`spring-cloud-starter-bootstrap`、`spring-boot-starter-amqp` |
| `product/server/src/main/resources/bootstrap.yml` | 新增 | 应用名 `product`、Config Client（Eureka 发现 `service-id: config`，`profile: dev`）、RabbitMQ、Eureka |
| `product/server/src/main/resources/application.yml` | 修改 | 保留本地数据源、JPA、端口 8080、日志作为兜底配置 |
| `product/server/src/main/java/com/imooc/product/service/impl/ProductServiceImpl.java` | 修改 | 注入 `AmqpTemplate`，拆分 `decreaseStockProcess()`（`@Transactional`），扣库存后发送 `productInfo` 消息 |
| `config-repo/product-dev.yml` | 新增 | `product` 服务 `dev` 环境配置（数据源、JPA、RabbitMQ、Eureka、日志） |
| `config-repo/order-dev.yml` | 修改 | 补充 `spring.rabbitmq`、`spring.redis` 配置 |
| `config-repo/README.md` | 修改 | 补充 `product-dev.yml` 说明 |

## 3. Config Client 接入

### 3.1 bootstrap.yml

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

- 项目配置中心服务名为 `config`（视频写作 `CONFIG`，统一为项目实际值）。
- `fail-fast` 设为 `false`：远程 `product-dev.yml` 尚未推送到 GitHub `master` 时应用仍可用本地 `application.yml` 启动，便于分支开发；配置中心可用时会覆盖本地同名配置。
- `spring-cloud-starter-bootstrap`：Spring Cloud 2020.0.x 默认关闭 bootstrap 上下文，缺少该依赖时 `bootstrap.yml` 不会加载（视频 Boot 2.0 不需要）。

### 3.2 配置仓库 product-dev.yml

文件：`config-repo/product-dev.yml`

```yaml
spring:
  application:
    name: product
  datasource:
    driver-class-name: com.mysql.cj.jdbc.Driver
    username: root
    password: 123456
    url: jdbc:mysql://127.0.0.1/SpringCloud_Sell?characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai
  jpa:
    show-sql: true
  rabbitmq:
    host: localhost
    port: 5672
    username: guest
    password: guest
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
logging:
  level:
    org.hibernate.type.descriptor.sql.BasicBinder: trace
```

> 注意：Config Server 读取的是远程 GitHub 仓库 `master` 分支的 `config-repo/`，本地 `config-repo/product-dev.yml` 需合并/推送到 `master` 后才会被配置中心下发；在此之前 `product` 使用本地 `application.yml` 兜底。

## 4. 扣库存与 MQ 发送

文件：`product/server/src/main/java/com/imooc/product/service/impl/ProductServiceImpl.java:46-82`

```java
@Override
public void decreaseStock(List<DecreaseStockInput> decreaseStockInputList) {
    List<ProductInfo> productInfoList = decreaseStockProcess(decreaseStockInputList);

    //发送mq消息
    List<ProductInfoOutput> productInfoOutputList = productInfoList.stream().map(e -> {
        ProductInfoOutput output = new ProductInfoOutput();
        BeanUtils.copyProperties(e, output);
        return output;
    }).collect(Collectors.toList());
    amqpTemplate.convertAndSend("productInfo", JsonUtil.toJson(productInfoOutputList));
}

@Transactional
public List<ProductInfo> decreaseStockProcess(List<DecreaseStockInput> decreaseStockInputList) {
    List<ProductInfo> productInfoList = new ArrayList<>();
    for (DecreaseStockInput decreaseStockInput : decreaseStockInputList) {
        Optional<ProductInfo> productInfoOptional = productInfoRepository.findById(decreaseStockInput.getProductId());
        if (!productInfoOptional.isPresent()) {
            throw new ProductException(ResultEnum.PRODUCT_NOT_EXIST);
        }
        ProductInfo productInfo = productInfoOptional.get();
        Integer result = productInfo.getProductStock() - decreaseStockInput.getProductQuantity();
        if (result < 0) {
            throw new ProductException(ResultEnum.PRODUCT_STOCK_ERROR);
        }
        productInfo.setProductStock(result);
        productInfoRepository.save(productInfo);
        productInfoList.add(productInfo);
    }
    return productInfoList;
}
```

要点：

- **先写库再发消息**：`decreaseStockProcess()` 完成数据库扣减并返回扣减后的商品列表，随后在 `decreaseStock()` 中组装 `ProductInfoOutput` 列表并发送消息，避免消息先于数据变更。
- **消息体**：`List<ProductInfoOutput>` 的整体 JSON（7-8 由单个对象改为列表）；队列名 `productInfo`。
- **转换**：`BeanUtils.copyProperties(productInfo, output)` 将 Entity 转为 `product-common` 的 `ProductInfoOutput`，字段同名（productId、productName、productPrice、productStock 等）。
- **`@Transactional` 生效范围注意**：`decreaseStockProcess()` 由同类方法 `decreaseStock()` 直接调用（自调用），未经过 Spring AOP 代理，事务注解实际不生效；这是视频代码的已知问题，详见分析文档第 5 节。

## 5. JsonUtil

文件：`product/common/src/main/java/com/imooc/product/utils/JsonUtil.java`

| 方法 | 作用 |
|---|---|
| `toJson(Object)` | 对象 → JSON 字符串（`ObjectMapper.writeValueAsString`） |
| `fromJson(String, Class)` | JSON → 普通对象 |
| `fromJson(String, TypeReference)` | JSON → 泛型对象（如 `List<ProductInfoOutput>`），order 的 `ProductInfoReceiver` 使用 |

- 异常仅 `printStackTrace()` 并返回 `null`，调用方需自行判空（存在空指针风险）。
- 放在 `product-common` 模块中，product 与 order 共同依赖 `product-common`，避免两边各自维护 JSON 工具。

## 6. 验证步骤

1. 启动 `eurkea`（8761）、`config`（8081）、本地 RabbitMQ（5672）、本地 Redis（6379）、MySQL。
2. 启动 `ProductApplication`（8080），确认可连接 RabbitMQ 并在 Eureka 中注册 `PRODUCT`。
3. 调用扣库存接口：

```bash
curl -X POST http://localhost:8080/product/decreaseStock \
  -H "Content-Type: application/json" \
  -d '[{"productId":"157875196366160022","productQuantity":1}]'
```

4. 观察 order 日志出现 `从队列【productInfo】接收到消息：[...]`，Redis 中 `product_stock_157875196366160022` 更新为扣减后的库存。
5. RabbitMQ 管理台 Queues 页应看到 `productInfo` 队列（消费者为 order 实例）。

## 7. 注意事项

- 启动顺序：`eurkea` → `config` → `order` / `product`；Redis、RabbitMQ、MySQL 需先就绪。
- `product` 本地 `application.yml` 保留数据源等配置作为兜底；`product-dev.yml` 推送到远程 `master` 后配置中心配置会覆盖本地同名项。
- 视频中 `product` 端口为 8080，`order` 为 8081；本项目 `order` 为 8082、`config` 为 8081、`product` 为 8080。
- 扣库存事务与 MQ 发送不是原子操作，数据库提交后 MQ 发送失败会丢消息；需要可靠投递时可引入本地消息表 / 事务消息 / RabbitMQ 发送确认与重试（见分析文档改进建议）。
