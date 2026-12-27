# 使用配置项

> 分支：`fuwu_10.5`
> 对应课程：第 10 章 服务容错 · 10-5 使用配置项
> 相关文档：[HystrixProperties 配置项分析](../doc/HystrixProperties_useConfig分析.md) | [探讨断路器模式](circuit-breaker.md)

## 1. 本节目标

10-3/10-4 的超时、断路器参数写在注解/代码中，修改需要重新编译发布。本节将超时配置迁移到 YAML 配置项，支持：

- 通过 `hystrix.command.default...` 设置全局默认超时；
- 通过 `hystrix.command.<commandKey>...` 为单个命令（如 `getProductInfoList`）覆盖超时；
- 配置随配置中心/本地配置加载，便于按环境调整。

## 2. 课程做法

`order/server/src/main/resources/bootstrap.yml` 增加配置（course 原值）： 

```yaml
hystrix:
  command:
    default:
      execution:
        isolation:
          thread:
            timeoutInMilliseconds: 1000
    getProductInfoList:
      execution:
        isolation:
          thread:
            timeoutInMilliseconds: 3000
```

- `hystrix.command.default.*`：所有命令的默认配置；
- `hystrix.command.getProductInfoList.*`：按命令名覆盖，未配置项回退 default；
- 去掉注解中的 `timeoutInMilliseconds` 配置项后，由 YAML 生效。

## 3. 本项目适配（Resilience4j）

### 3.1 配置项绑定类

新增 `order/.../config/HystrixProperties.java`，绑定相同结构的 `hystrix.command.*` 配置：

```java
@Data
@Component
@ConfigurationProperties(prefix = "hystrix")
public class HystrixProperties {

    private Map<String, Command> command = new HashMap<>();

    public Long resolveTimeoutInMilliseconds(String commandKey) {
        Long commandTimeout = getTimeout(commandKey);
        if (commandTimeout != null) {
            return commandTimeout;
        }
        Long defaultTimeout = getTimeout("default");
        return defaultTimeout != null ? defaultTimeout : 1000L;
    }
    // 嵌套 Command → Execution → Isolation → ThreadProps(timeoutInMilliseconds) 便于绑定 YAML 层级
}
```

### 3.2 转换为 Resilience4j TimeLimiter 配置

`Resilience4jConfig` 注入 `HystrixProperties`，创建 CircuitBreaker 时按 id 解析超时：

```java
public Customizer<Resilience4JCircuitBreakerFactory> defaultCustomizer() {
    return factory -> factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
            .timeLimiterConfig(TimeLimiterConfig.custom()
                    .timeoutDuration(Duration.ofMillis(
                            hystrixProperties.resolveTimeoutInMilliseconds(id)))
                    .build())
            .circuitBreakerConfig(CircuitBreakerConfig.custom()
                    .failureRateThreshold(60)
                    .slidingWindowSize(10)
                    .minimumNumberOfCalls(10)
                    .waitDurationInOpenState(Duration.ofSeconds(10))
                    .permittedNumberOfCallsInHalfOpenState(5)
                    .build())
            .build());
}
```

### 3.3 YAML 配置

`order/server/src/main/resources/bootstrap.yml` 增加与课程一致的配置：

```yaml
hystrix:
  command:
    default:
      execution:
        isolation:
          thread:
            timeoutInMilliseconds: 1000
    getProductInfoList:
      execution:
        isolation:
          thread:
            timeoutInMilliseconds: 3000
```

> 断路器阈值（60% / 窗口 10 / 休眠 10s）仍由 `Resilience4jConfig` 中的 `CircuitBreakerConfig` 提供；
> 超时时间由 YAML 配置项决定：`getProductInfoList` 取 3000ms，其余命令取 default 1000ms。

## 4. 测试

前置：Eureka、Config、product（8080，休眠 2 秒）、order（8082）启动（修改后需重启 order）。

```bash
# 1. getProductInfoList 配置为 3000ms，product 休眠 2000ms → 正常返回商品数据（约 2 秒）
curl -w "\n耗时: %{time_total}s\n" "http://localhost:8082/getProductInfoList?number=1"

# 2. 偶数请求直接返回 success
curl "http://localhost:8082/getProductInfoList?number=2"

# 3. 验证默认超时 1000ms：临时删除 bootstrap.yml 中的 getProductInfoList 覆盖项（只用 default 1000ms）
#    重启 order 后访问 number=1 → 2000ms > 1000ms，返回默认降级：
#    默认提示：太拥挤了，请稍后再试~~
curl "http://localhost:8082/getProductInfoList?number=1"
```

## 5. 课程 Hystrix 配置项与本项目对照

| 课程配置项 | 本项目 | 说明 |
|---|---|---|
| `hystrix.command.default.execution.isolation.thread.timeoutInMilliseconds` | 同名 YAML → `HystrixProperties` → `TimeLimiterConfig.timeoutDuration` | 全局默认超时 1000ms |
| `hystrix.command.getProductInfoList.execution.isolation.thread.timeoutInMilliseconds` | 同名 YAML → 按命令 id 解析 | 单独覆盖为 3000ms |
| `@HystrixCommand(commandProperties = ...)` | 从 YAML 读取，移除代码硬编码超时 | 配置与代码解耦 |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `order/server/src/main/java/com/imooc/order/config/HystrixProperties.java` | 绑定 `hystrix.command.*` 配置，解析命令超时 |
| `order/server/src/main/java/com/imooc/order/config/Resilience4jConfig.java` | 使用 `HystrixProperties` 构建 TimeLimiterConfig |
| `order/server/src/main/resources/bootstrap.yml` | 新增 `hystrix.command.default` 与 `getProductInfoList` 超时配置 |
