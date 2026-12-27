# 服务追踪（上）

> 分支：`fuwu_11.1`
> 对应课程：第 11 章 服务跟踪 · 11-1 服务追踪（上）
> 相关文档：[服务追踪（上）分析](../doc/ServiceTracing_upper分析.md) | [服务追踪（下）](service-tracing-lower.md)

## 1. 为什么需要服务追踪

微服务调用链中，一次请求可能经过 order → product 等多个服务，日志分散在各服务中，排查问题困难：

- 无法快速判断一次失败请求经过了哪些服务、每个服务耗时多少；
- 日志没有统一的请求标识，难以串联；
- 出现慢调用/异常时难以定位具体环节。

**Spring Cloud Sleuth** 为请求生成链路标识（`traceId`、`spanId`），自动在日志和 HTTP 调用（Feign/RestTemplate）之间传递，并上报到 **Zipkin** 进行存储与展示。

## 2. 集成步骤（课程）

1. **引入依赖**：在需要追踪的服务（order、product）中引入 Sleuth 与 Zipkin 依赖；
2. **启动 Zipkin Server**：

```bash
docker run -d -p 9411:9411 openzipkin/zipkin
```

   浏览器访问 `http://localhost:9411/zipkin/` 查看链路数据；
3. **配置参数**：配置 Zipkin 上报地址与采样率。

### 课程依赖（较老版本）

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-sleuth</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-sleuth-zipkin</artifactId>
</dependency>
```

### 课程配置

```yaml
spring:
  zipkin:
    base-url: http://localhost:9411/
  sleuth:
    sampler:
      percentage: 1
```

- `spring.sleuth.sampler.percentage`：采样比例（1 = 100% 采集）；Sleuth 默认采样率为 0.1（10%），本地验证链路时可设为 1；
- 课程中配置写在 `order/server/src/main/resources/bootstrap.yml`。

## 3. 本项目适配（Spring Cloud 2020.0.6 / Sleuth 3.0）

1. **依赖**：在 `order/server/pom.xml` 与 `product/server/pom.xml` 增加：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-sleuth</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-sleuth-zipkin</artifactId>
</dependency>
```

2. **配置**（放配置中心下发的 `config-repo/order-dev.yml`、`config-repo/product-dev.yml`）：

```yaml
spring:
  zipkin:
    base-url: http://localhost:9411/
  sleuth:
    sampler:
      probability: 1.0
```

> 版本差异：Sleuth 3.x 使用 `spring.sleuth.sampler.probability`（0~1 的小数，默认 0.1），
> 课程旧版使用的 `spring.sleuth.sampler.percentage` 已不再使用；本地验证设为 `1.0` 采集全部请求。

3. **日志**：`order/server/src/main/resources/bootstrap.yml` 增加 Feign 日志级别：

```yaml
logging:
  level:
    org.springframework.cloud.openfeign: debug
```

> Sleuth 接入后日志格式会带上 `[应用名, traceId, spanId, 是否上报]`，例如：
> `INFO [order,5f1c...,a1b2...,true] c.i.o.controller...`

4. **配置同步**：`config-repo/` 只是本地副本，修改 `order-dev.yml` / `product-dev.yml` 后需同步到配置中心远程仓库 `springcloudmuke_repo` 并刷新/重启服务。

## 4. 测试

前置：启动 Zipkin（可用 Docker，或使用已有可用的 Zipkin 服务 9411 端口）、Eureka、Config、product、order。

```bash
# 1. 访问 Zipkin UI
open http://localhost:9411/zipkin/

# 2. 触发 order → product 调用（如订单创建 / Feign 测试接口）
curl "http://localhost:8082/getProductList"

# 3. 观察 order 与 product 控制台日志：同一请求的 traceId 相同，spanId 不同且 product 的 parent 为 order 的 spanId
# 日志示例：
# order   [order, 3f1a2b..., 9c8d..., true] ...
# product [product, 3f1a2b..., 7e6f..., true] ...

# 4. 在 Zipkin UI 中选择 service=order，点击 Find Traces 查看链路，点开可看到 order → product 的 span 耗时
```

> 无需修改代码即可完成追踪：Sleuth 自动为 Spring MVC、RestTemplate、Feign、RabbitMQ 等组件埋点。

## 5. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `order/server/pom.xml` | 增加 `spring-cloud-starter-sleuth`、`spring-cloud-sleuth-zipkin` |
| `product/server/pom.xml` | 增加 `spring-cloud-starter-sleuth`、`spring-cloud-sleuth-zipkin` |
| `config-repo/order-dev.yml` | 增加 `spring.zipkin.base-url`、`spring.sleuth.sampler.probability` |
| `config-repo/product-dev.yml` | 同上 |
| `order/server/src/main/resources/bootstrap.yml` | 增加 Feign 日志级别 `logging.level.org.springframework.cloud.openfeign: debug` |
