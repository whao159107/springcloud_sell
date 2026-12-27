# 服务追踪（上）分析

> 所属模块：`order`、`product`（Spring Cloud Sleuth + Zipkin）
> 功能：为微服务调用链生成 traceId/spanId，并上报 Zipkin 实现链路追踪与查询
> 对应视频：第 11 章 服务跟踪 · 11-1 服务追踪（上）
> 相关文档：[服务追踪（上）](../docs/guide/service-tracing-upper.md)

---

## 1. 概述

- 内容定位：11-1 讲解链路监控的意义，演示 Spring Cloud Sleuth + Zipkin 的集成步骤：引入依赖、启动 Zipkin Server、配置参数，并通过 order → product 调用查看链路。
- 调用链示意：

```text
客户端请求 order
  [order, traceId=3f1a, spanId=9c8d, parent=null]（根 Span）
    → Feign/RestTemplate 调用 product，请求头携带 B3 追踪信息（X-B3-TraceId / X-B3-SpanId 等）
        [product, traceId=3f1a, spanId=7e6f, parent=9c8d]（子 Span）
        → 响应回传，Sleuth 计算耗时，Span 上报 Zipkin Collector
  → Zipkin UI 按 traceId 查询：一条 Trace 包含 order、product 两个 Span
```

- 核心区别：

| 维度 | 无追踪 | Sleuth + Zipkin |
|---|---|---|
| 日志 | 各服务日志孤立，无统一请求标识 | 日志自动带 `[app, traceId, spanId, exportable]` |
| 跨服务串联 | 人工按时间/参数猜测 | 同一 traceId 自动串联 |
| 耗时分析 | 难以定位慢在哪一跳 | Zipkin 展示每个 Span 耗时与时间轴 |
| 接入成本 | 无 | 加依赖 + 配置 Zipkin 地址与采样率，业务代码零侵入 |

| 版本差异 | Sleuth 2.x（课程） | Sleuth 3.0（本项目） |
|---|---|---|
| 采样率属性 | `spring.sleuth.sampler.percentage` | `spring.sleuth.sampler.probability` |
| 默认采样率 | 0.1 | 0.1 |
| Zipkin 依赖 | `spring-cloud-starter-zipkin` / `sleuth-zipkin` | `spring-cloud-starter-sleuth` + `spring-cloud-sleuth-zipkin` |

- 命令示例：

```bash
docker run -d -p 9411:9411 openzipkin/zipkin
curl "http://localhost:8082/getProductList"
```

- 限制条件：需要 Zipkin Server 可访问（本项目默认 `http://localhost:9411/`）；采样率 `probability: 1.0` 仅建议开发环境使用，生产应调低采样率以控制开销；Zipkin 服务不可用不会阻断业务请求，但链路数据会丢失（需关注日志警告）。

## 2. 主流程图

### 2.1 Sleuth 链路追踪与上报流程

![Sleuth 链路追踪与上报流程](pic/ServiceTracing_upper_span.svg)

## 3. 主要配置/组件分析

### 主要分析项清单

| 项 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `spring.zipkin.base-url` 配置 | 是 | 展开分析 | 指定 Zipkin 上报地址 |
| `spring.sleuth.sampler.probability` 配置 | 是 | 展开分析 | 控制采样率 |
| `spring-cloud-starter-sleuth` 依赖 | 是 | 框架说明 | 自动埋点与日志/请求头传递 traceId |
| `spring-cloud-sleuth-zipkin` 依赖 | 是 | 框架说明 | 将 Span 上报 Zipkin |
| `logging.level.org.springframework.cloud.openfeign` | 否 | 汇总表格 | 输出 Feign 调用日志，便于配合 traceId 观察 |

### 3.1 Zipkin 配置（config-repo/order-dev.yml、product-dev.yml）

```yaml
spring:
  zipkin:
    base-url: http://localhost:9411/
  sleuth:
    sampler:
      probability: 1.0
```

**要点**：

- **`zipkin.base-url`**：Sleuth 的 Zipkin Reporter 把收集到的 Span 以 HTTP/JSON（或消息）方式发送到 `http://localhost:9411/api/v2/spans`；
- **`sleuth.sampler.probability: 1.0`**：采样率 100%，本地验证确保所有请求都能在 Zipkin 看到；默认 0.1（10%）；
- **未采样请求**：日志中 exportable 为 false，不会上报 Zipkin，但 traceId/spanId 仍会在本服务日志中出现（取决于实现）；
- **版本差异**：课程为 `spring.sleuth.sampler.percentage: 1`，本项目 Sleuth 3.0 改为 `probability`（0~1）。

### 3.2 依赖与自动埋点机制

| 组件 | 作用 |
|---|---|
| `spring-cloud-starter-sleuth` | 自动为 Spring MVC、RestTemplate、Feign、RabbitMQ、Spring Cloud Stream 等埋点；生成 traceId/spanId；日志输出带追踪信息 |
| `spring-cloud-sleuth-zipkin` | 通过 Brave Zipkin Reporter 将 Span 发送到 Zipkin；自动配置 `ZipkinAutoConfiguration` |
| TraceContext 传播 | 跨进程调用通过 B3 请求头（`X-B3-TraceId`、`X-B3-SpanId`、`X-B3-ParentSpanId`、`X-B3-Sampled`）传递上下文 |
| Feign 日志 | `logging.level.org.springframework.cloud.openfeign: debug` 输出 Feign 调用细节，结合 traceId 观察调用链路 |

**要点**：

- **零侵入**：业务代码无需修改即可获得追踪能力；
- **父子关系**：product 收到 order 发来的 B3 请求头后，创建子 Span，其 parentSpanId 指向 order 的 spanId；
- **异步消息**：Sleuth 同样支持 RabbitMQ/Spring Cloud Stream 的消息追踪（本项目第 7 章已有 MQ），可在 Zipkin 看到异步 Span。

### 辅助配置

| 配置 | 说明 |
|---|---|
| `logging.level.org.springframework.cloud.openfeign: debug`（order bootstrap.yml） | 开启 Feign 日志（debug），配合 Sleuth 观察请求耗时与链路 |
| Zipkin Server 启动命令 `docker run -d -p 9411:9411 openzipkin/zipkin` | 本地启动 Zipkin 服务，UI 端口 9411 |

**对象转换**：无业务对象转换；框架在 HTTP 头与日志 MDC 中注入 traceId/spanId。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 统一链路标识 | traceId 标识一次完整请求，spanId 标识每个服务/操作 |
| 自动传播 | Sleuth 自动传递 B3 头，无需手工透传 |
| 采样控制开销 | 生产环境按需设置 sampling probability，避免全量上报影响性能 |
| 存储与查询分离 | Sleuth 负责采集，Zipkin 负责存储与查询展示 |
| 配置集中 | 追踪配置放配置中心，order/product 统一管理 |

## 5. 已知问题 / 风险

- **Zipkin 单机/可用性**：本地 Docker Zipkin Server 内存存储无持久化，重启数据丢失；生产需分布式存储与高可用。
- **全量采样开销**：`probability: 1.0` 生产全量采样会增加网络/存储/CPU 开销，应使用较低采样率（如 0.1 或动态采样）。
- **配置需同步**：本项目 `order-dev.yml` / `product-dev.yml` 修改后需推送到 Gitee 配置仓库，否则服务启动读不到 Zipkin 配置。
- **Zipkin 不可用**：上报失败通常不影响业务，但会有日志报错且链路丢失；需本地降级/缓冲/告警。
- **日志量增大**：Feign debug 日志 + Sleuth 日志较多，生产应关闭 debug 级别。
- **敏感参数**：追踪数据可能包含请求信息，需注意隐私与日志脱敏。

## 6. 建议改进方向

1. 生产使用 Zipkin + Elasticsearch/MySQL 持久化存储，或接入 SkyWalking/OpenTelemetry 等平台。
2. 使用动态采样（Sleuth `Sampler` 自定义 Bean 或配置中心调整采样率），按接口/流量调整采样。
3. 将追踪与告警结合：按 trace 查询异常调用，或在指标中关联 traceId。
4. 关闭生产 Feign debug 日志，仅在排障时开启。
5. 结合第 10 章容错指标，构建“指标 + 链路 + 日志”的可观测性体系。
