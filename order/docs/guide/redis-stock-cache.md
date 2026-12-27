# 使用 Redis 缓存库存（MQ 中）

> 分支：`yibuxiaoxi_7.7`
> 对应课程：第 7 章 消息和异步 · 7-7 商品和订单服务中使用 MQ（中）
> 相关文档：[ProductInfoReceiver Redis 缓存分析](../doc/ProductInfoReceiver_redis分析.md)

## 1. 目标

1. order 服务接入 Redis（`spring-boot-starter-data-redis`）；
2. `ProductInfoReceiver` 将 `productInfo` 队列消息解析为 `ProductInfoOutput` 对象；
3. 将商品最新库存写入 Redis：`product_stock_<productId> = <productStock>`，为后续异步扣库存做准备。

## 2. 变更内容

### 2.1 依赖与配置

`order/server/pom.xml` 新增：

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-redis</artifactId>
</dependency>
```

`order/server/src/main/resources/bootstrap.yml` 增加：

```yaml
spring:
  redis:
    host: localhost
    port: 6379
```

`config-repo/order-dev.yml` 同步增加 `spring.redis` 配置。

### 2.2 ProductInfoReceiver 解析并写 Redis

文件：`order/server/src/main/java/com/imooc/order/message/ProductInfoReceiver.java`

```java
@Slf4j
@Component
public class ProductInfoReceiver {

    private static final String PRODUCT_STOCK_TEMPLATE = "product_stock_%s";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @RabbitListener(queuesToDeclare = @Queue("productInfo"))
    public void process(String message) {
        //message => ProductInfoOutput
        ProductInfoOutput productInfoOutput = (ProductInfoOutput) JsonUtil.fromJson(message, ProductInfoOutput.class);
        log.info("从队列【{}】接收到消息：{}", "productInfo", productInfoOutput);

        //存储到redis中
        stringRedisTemplate.opsForValue().set(
                String.format(PRODUCT_STOCK_TEMPLATE, productInfoOutput.getProductId()),
                String.valueOf(productInfoOutput.getProductStock()));
    }
}
```

- 本分支 product 仍发送单条 `ProductInfoOutput`（7-6 版本），因此这里按单个对象解析；
- key 模板 `product_stock_%s`，例如 `product_stock_157875196366160022`；
- value 为库存整数的字符串表示。

## 3. 验证

```bash
# 1. 启动 Redis（本机 6379；视频用 docker run -d -p 6379:6379 redis:4.0.8）
# 2. 启动 eurkea → config → order → product
# 3. 调用商品扣库存
curl -X POST http://localhost:8080/product/decreaseStock \
  -H "Content-Type: application/json" \
  -d '[{"productId":"157875196366160022","productQuantity":1}]'
# 4. order 日志：从队列【productInfo】接收到消息：ProductInfoOutput(...)
# 5. 查看 Redis：
#    redis-cli GET product_stock_157875196366160022
```

## 4. 注意事项

- Redis 未启动时 order 可正常启动，但消费消息写 Redis 会抛连接异常并重试。
- 当前消息体是单个对象；7-8 将改为 `List<ProductInfoOutput>`，消费端需改用 `TypeReference` 解析并循环写入。
- Redis 值为整值覆盖而非原子扣减，7-9/7-10 的异步扣库存设计才会引入原子预扣与补偿。
