# HystrixProperties 配置项分析

> 所属类：`com.imooc.order.config.HystrixProperties`、`com.imooc.order.config.Resilience4jConfig`
> 功能：从 YAML 配置项 `hystrix.command.*` 绑定超时配置，并按命令 id 解析转换为 Resilience4j TimeLimiterConfig
> 对应视频：第 10 章 服务容错 · 10-5 使用配置项
> 相关文档：[使用配置项](../docs/guide/use-config-properties.md)

---

## 1. 概述

- 函数定位：配置加载链路：

```text
order bootstrap.yml
  hystrix.command.default.execution.isolation.thread.timeoutInMilliseconds: 1000
  hystrix.command.getProductInfoList...timeoutInMilliseconds: 3000
        ↓ Spring Boot ConfigurationProperties 绑定
  HystrixProperties（Map<String, Command>）
        ↓ Resilience4jConfig.defaultCustomizer() 按命令 id 调用
  HystrixProperties.resolveTimeoutInMilliseconds(id)
        ↓
  TimeLimiterConfig.timeoutDuration(Duration.ofMillis(...))
        ↓ 运行时
  CircuitBreakerFactory.create("getProductInfoList") → run(...) 使用 3000ms 超时
```

- 核心区别：

| 维度 | 10-3/10-4 代码配置 | 10-5 配置项（本节） |
|---|---|---|
| 超时位置 | `Resilience4jConfig` 中硬编码 3000L/1000L | YAML 的 `hystrix.command.*` |
| 修改成本 | 改代码重新编译 | 改配置重启/刷新即可 |
| 按命令覆盖 | if 判断命令 id | `command` Map 按 key 查找，缺省回退 default |
| 数据结构 | 简单表达式 | 嵌套 `Map<String, Command>` 绑定 YAML 层级 |

- 命令示例：

```bash
curl "http://localhost:8082/getProductInfoList?number=1"
```

- 限制条件：配置文件加载后修改需要重启（或配合配置中心刷新）；YAML 中 map key（如 `getProductInfoList`）需与 `circuitBreakerFactory.create(id)` 的 id 一致，否则会回退到 default 超时。

## 2. 主流程图

### 2.1 配置项绑定与超时解析流程

![配置项绑定与超时解析流程](pic/HystrixProperties_binding.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `HystrixProperties.resolveTimeoutInMilliseconds(String)` | 是 | 展开分析 | 按命令 id 解析超时，含回退 default 逻辑 |
| `Resilience4jConfig.defaultCustomizer()` | 是 | 展开分析 | 使用解析结果构建 TimeLimiterConfig |
| `HystrixProperties.getTimeout(String)` | 否 | 汇总表格 | 逐层判空读取嵌套配置 |
| 嵌套类 `Command/Execution/Isolation/ThreadProps` | 否 | 汇总表格 | 仅用于绑定 YAML 层级 |

### 3.1 HystrixProperties.resolveTimeoutInMilliseconds（36-43 行）

```java
public Long resolveTimeoutInMilliseconds(String commandKey) {
    Long commandTimeout = getTimeout(commandKey);
    if (commandTimeout != null) {
        return commandTimeout;
    }
    Long defaultTimeout = getTimeout("default");
    return defaultTimeout != null ? defaultTimeout : 1000L;
}
```

**要点**：

- **按命令优先**：先查 `hystrix.command.<commandKey>...timeoutInMilliseconds`，例如 `getProductInfoList` 得到 3000ms；
- **回退默认**：未配置命令级超时时读取 `hystrix.command.default...`，本例为 1000ms；
- **兜底硬编码**：两处都未配置时最终返回 1000ms，与 Hystrix/Resilience4j 默认超时一致；
- **getTimeout 判空**（45-53 行）：逐层判断 `Command`、`Execution`、`Isolation`、`ThreadProps` 是否为空，避免 YAML 缺少层级导致 NPE。

### 3.2 Resilience4jConfig.defaultCustomizer（29-44 行）

```java
@Bean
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

**要点**：

- **配置驱动**：`timeoutDuration` 不再写死数值，而是调用 `hystrixProperties.resolveTimeoutInMilliseconds(id)`；
- **与命令 id 关联**：`HystrixController` 中 `circuitBreakerFactory.create("getProductInfoList")` 的 id 决定读取哪一段 YAML 配置；
- **断路器配置保留**：失败率 60%、窗口 10、休眠 10 秒、半开探测 5 仍在本方法设置，也可后续扩展为 YAML 配置。

### 辅助说明

| 类/函数 | 说明 |
|---|---|
| `HystrixProperties.getTimeout(String)`（45-53 行） | 从 `Map<String, Command>` 逐层取值，任一为空返回 null |
| `Command` / `Execution` / `Isolation` / `ThreadProps`（55 行起） | 嵌套属性类，对应 `command.<key>.execution.isolation.thread.timeoutInMilliseconds` 层级 |
| `@ConfigurationProperties(prefix = "hystrix")` | 将 YAML 绑定为 Java 对象 |
| `order bootstrap.yml` | 配置 `default` 1000ms、`getProductInfoList` 3000ms |

**对象转换**：YAML 配置 → `HystrixProperties` 嵌套对象 → `Long timeoutInMilliseconds` → `Duration` → `TimeLimiterConfig`，属于配置到运行时对象的转换。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 配置与代码分离 | 超时等参数外置到 YAML，便于运维按环境调整 |
| 命名保持一致 | 沿用课程 `hystrix.command.*` 键名，方便与课程配置对照 |
| default + 命令覆盖 | 先取命令配置，再取 default，最后兜底 1000ms |
| 类型转换 | 通过 Customizer 将自定义配置转换为 Resilience4j 的 TimeLimiterConfig |

## 5. 已知问题 / 风险

- **命令名需一致**：YAML 中的 `getProductInfoList` 必须与代码 `create("getProductInfoList")` 完全一致，否则静默回退到 default，排查不易。
- **无配置校验/日志**：配置值非法（如负数、0）或命令未匹配时没有告警日志。
- **配置变更需重启**：当前配置在启动时绑定到 `HystrixProperties`，未接入配置中心刷新（`@RefreshScope`）；生产可结合第 6 章 Config + Bus 动态刷新。
- **仅迁移了超时**：断路器阈值仍写在 `Resilience4jConfig`，未完全配置化。
- **嵌套类较多**：为兼容课程 YAML 层级定义了四层嵌套类，代码略冗长，可评估直接使用 Resilience4j 原生 `resilience4j.timelimiter` 配置格式。
- **演示性 sleep 仍在**：product 接口的 `Thread.sleep(2000)` 仍保留，影响真实调用耗时。

## 6. 建议改进方向

1. 为 `HystrixProperties` 增加 `@Validated` 约束与非法配置告警。
2. 将断路器阈值也迁移到 YAML（或改用 Resilience4j 原生配置项 `resilience4j.circuitbreaker`）。
3. 结合配置中心 + `@RefreshScope` 实现超时参数动态调整。
4. 统一命令名常量，避免 YAML 与 Java 字符串不一致。
5. 上线前移除演示用 sleep，并通过压测确定合适的超时值。
