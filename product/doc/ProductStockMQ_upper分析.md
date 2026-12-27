# Product 扣库存与 MQ 发送（上）分析

> 所属模块：`product`（`product-server`）+ `order`（`ProductInfoReceiver`）
> 功能：product 扣库存后发送单条 `ProductInfoOutput` JSON 消息到 `productInfo` 队列，order 监听并打印
> 对应视频：第 7 章 消息和异步 · 7-6 商品和订单服务中使用 MQ（上）
> 相关文档：[Product 接入配置中心与 MQ 发送（上）](../docs/guide/config-client-mq-upper.md)

---

## 1. 概述

- 函数定位：`POST /product/decreaseStock` → `ProductServiceImpl.decreaseStock()` → 校验/更新库存 → `BeanUtils.copyProperties` 转 `ProductInfoOutput` → `JsonUtil.toJson` → `AmqpTemplate.convertAndSend("productInfo", json)` → RabbitMQ `productInfo` → order `ProductInfoReceiver.process(String)` → `log.info`
- 入口信息：
  - HTTP：`POST /product/decreaseStock`（product 8080），请求体 `List<DecreaseStockInput>`
  - 消息队列：`productInfo`（由 order `@RabbitListener(queuesToDeclare = @Queue("productInfo"))` 声明）
  - 配置：`product/server/src/main/resources/bootstrap.yml`（Config Client，`profile: dev`）
- 核心区别：

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 同步 Feign 调用（第 5 章） | order 直接调用 product 扣库存 | 实时、调用方立即得知失败 | 强耦合、响应慢 |
| 扣库存 + MQ 通知（本项目） | product 写库后发消息，order 异步消费 | 服务解耦、可扩展多消费者 | 依赖 MQ；写库与发消息非原子 |
| 单条消息（7-6） vs 列表消息（7-8） | 每个商品发一条 / 一次请求发一条列表 | 单条简单；列表消息数量少 | 单条消息量多、消费端多次处理；列表需泛型反序列化 |

- 调用链：`ProductController.decreaseStock()` → `ProductServiceImpl.decreaseStock()` → 循环：`findById` → 库存校验 → `save` → 转 `ProductInfoOutput` → `amqpTemplate.convertAndSend("productInfo", JsonUtil.toJson(output))` → RabbitMQ → `order.ProductInfoReceiver.process(String)` → 日志打印
- 命令示例：

```bash
curl -X POST http://localhost:8080/product/decreaseStock \
  -H "Content-Type: application/json" \
  -d '[{"productId":"157875196366160022","productQuantity":1}]'
```

- 限制条件：需启动 Eureka、Config Server、MySQL、RabbitMQ、order 接收端；`product-dev.yml` 需推送远程 `master` 才被 Config Server 下发；order 未启动时 `productInfo` 队列不存在且消息会丢失。

## 2. 主流程图

### 2.1 扣库存发送单条消息流程（上）

![Product 扣库存与 MQ 发送（上）流程](pic/ProductStockMQ_upper.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `ProductController.decreaseStock()` | 是 | 展开分析 | HTTP 入口，转发 Service |
| `ProductServiceImpl.decreaseStock()` | 是 | 展开分析 | 循环扣库存并发送单条消息 |
| `JsonUtil.toJson()` | 是 | 展开分析（跨模块） | 对象转 JSON |
| `ProductInfoReceiver.process(String)` | 是 | 展开分析 | order 侧接收消息 |
| `Config Client` 加载 | 是 | 展开分析 | product 通过配置中心获取数据源/RabbitMQ |

### 3.1 ProductController.decreaseStock（97-100）

```java
@PostMapping("/decreaseStock")
public void decreaseStock(@RequestBody List<DecreaseStockInput> decreaseStockInputList) {
    productService.decreaseStock(decreaseStockInputList);
}
```

**要点**：

- HTTP 入口，`POST /product/decreaseStock`，返回 void。
- 仅做转发，无校验，依赖 Service 抛出 `ProductException`。

### 3.2 ProductServiceImpl.decreaseStock（7-6 版本）

```java
@Override
public void decreaseStock(List<DecreaseStockInput> decreaseStockInputList) {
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

        //发送mq消息
        ProductInfoOutput productInfoOutput = new ProductInfoOutput();
        BeanUtils.copyProperties(productInfo, productInfoOutput);
        amqpTemplate.convertAndSend("productInfo", JsonUtil.toJson(productInfoOutput));
    }
}
```

**要点**：

- **每条商品发一条消息**：消息体为单个 `ProductInfoOutput` 对象 JSON。
- **先写库后发消息**：`save` 在发送之前；但每条 `save` 独立提交，后续商品异常时前面库存已扣、消息已发。
- **DTO 转换**：`BeanUtils.copyProperties` 复制同名属性到 `ProductInfoOutput`。
- **无事务**：本分支方法未加 `@Transactional`，也无批量校验。

### 3.3 JsonUtil（product-common）

```java
public static String toJson(Object object) { ... }
public static Object fromJson(String string, Class classType) { ... }
```

**要点**：

- 静态 `ObjectMapper`；序列化/反序列化异常只 `printStackTrace` 并返回 `null`。
- 7-6 只有 `Class` 重载；7-8 为列表解析增加 `TypeReference` 重载。

### 3.4 ProductInfoReceiver.process（order，7-6 版本）

```java
@RabbitListener(queuesToDeclare = @Queue("productInfo"))
public void process(String message) {
    //message => ProductInfoOutput
    log.info("从队列【{}】接收到消息：{}", "productInfo", message);
}
```

**要点**：

- 监听 `productInfo` 队列并自动声明；本节仅打印原始 JSON 字符串。
- 消费端尚未解析对象，7-7 开始解析并写 Redis。

### 辅助组件

| 组件 | 说明 |
|---|---|
| `spring-cloud-config-client` + `spring-cloud-starter-bootstrap` | product Config Client 与 bootstrap 加载 |
| `spring-boot-starter-amqp` | `AmqpTemplate` 自动配置 |
| `config-repo/product-dev.yml` | product dev 环境配置仓库文件 |
| `ProductInfoOutput`（product-common） | 跨服务消息 DTO |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| product 接入配置中心 | 数据源/RabbitMQ 等配置集中下发，本地保留兜底 |
| 扣库存后发消息 | 通知下游库存已变化，避免订单服务直接耦合商品服务 |
| 共享 DTO 与 JsonUtil | product 与 order 共用 product-common |
| order 声明队列 | `queuesToDeclare` 保证消费者启动时自动创建 `productInfo` |

## 5. 已知问题 / 风险

- **写库与发消息非原子**：`save` 成功后 `convertAndSend` 失败会丢消息且库存已扣，无补偿。
- **单条消息粒度**：每件商品一条消息，订单含多商品时消息数量增加；7-8 改为列表。
- **JsonUtil 吞异常**：序列化失败返回 `null`，发送 null 消息语义不明。
- **order 未启动时消息丢失**：默认交换机直接按队列名投递，队列不存在（未被声明）消息被丢弃。
- **无事务**：多商品扣减中途异常不会回滚已扣库存、也不会撤回已发消息。
- **配置仓库未推送**：`product-dev.yml` 在分支未合并前不生效，实际使用本地 `application.yml`。

## 6. 建议改进方向

1. 为扣库存方法增加事务（抽出独立 Bean 解决自调用问题），先全部校验再统一保存；7-8 已做事务方法拆分但自调用问题仍存在。
2. 消息体改为列表（7-8 已实施），减少消息数量并统一处理。
3. 引入本地消息表/发送确认保证写库与消息的一致性。
4. 由生产端或配置类统一声明 `productInfo` 队列，避免消费者未启动时消息丢失。
5. `JsonUtil` 抛出异常或返回 `Optional`，避免 null 传播。
