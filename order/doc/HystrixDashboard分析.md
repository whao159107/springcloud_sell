# 断路器指标与监控分析

> 所属模块：`order`（Actuator + Micrometer + Resilience4j 指标）
> 功能：暴露容错相关指标，替代课程中的 Hystrix Dashboard 观察断路器与调用情况
> 对应视频：第 10 章 服务容错 · 10-7 hystrix-dashboard
> 相关文档：[hystrix-dashboard](../docs/guide/hystrix-dashboard.md)

---

## 1. 概述

- 内容定位：课程 10-7 通过 Hystrix Dashboard 监控 `/getProductInfoList` 的调用与断路器状态；本项目 Spring Cloud 2020.0.6 已移除 Hystrix Dashboard，本节改用 Spring Boot Actuator 暴露 Resilience4j/Micrometer 指标，并说明现代可观测性方案。

```text
order /getProductInfoList 调用
  → CircuitBreaker（Resilience4j）统计成功/失败/超时/状态
  → Micrometer 指标（resilience4j.circuitbreaker.*）
  → Actuator /actuator/metrics、/actuator/health
  → （推荐）Prometheus 抓取 → Grafana 面板展示
```

- 核心区别：

| 维度 | 课程 Hystrix Dashboard | 本项目 Actuator + Micrometer + Resilience4j |
|---|---|---|
| 组件 | `spring-cloud-starter-netflix-hystrix-dashboard` | `spring-cloud-starter-circuitbreaker-resilience4j` + actuator |
| 开启方式 | `@EnableHystrixDashboard` | 自动配置，配置暴露端点即可 |
| 数据来源 | `/actuator/hystrix.stream`（SSE） | `/actuator/metrics` / `/actuator/prometheus` |
| 可视化 | 内置 Hystrix Dashboard 页面（`/hystrix`） | Grafana / Spring Boot Admin / 第三方面板 |
| 生命周期 | 已停止维护并被 Spring Cloud 移除 | 官方推荐方案之一 |

- 命令示例：

```bash
curl "http://localhost:8082/actuator/metrics/resilience4j.circuitbreaker.calls"
curl "http://localhost:8082/actuator/health"
```

- 限制条件：本项目未引入 Prometheus registry，因此只能通过 `/actuator/metrics` 查看 JSON；`management.endpoints.web.exposure.include: "*"` 仅建议本地使用，生产需限制暴露端点并加权限。

## 2. 主流程图

### 2.1 容错指标暴露链路

![容错指标暴露链路](pic/HystrixDashboard_metricsFlow.svg)

## 3. 主要配置/组件分析

### 主要分析项清单

| 项 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `management.endpoints.web.exposure.include` | 是 | 展开分析 | 暴露 Actuator 指标端点 |
| Resilience4j Micrometer 指标绑定 | 是 | 框架说明 | 将断路器的调用/状态/失败率转换为指标 |
| `endpoint.health.show-details` | 否 | 汇总表格 | 展示健康详情 |

### 3.1 Actuator 端点暴露配置（bootstrap.yml）

```yaml
management:
  endpoints:
    web:
      exposure:
        include: "*"
  endpoint:
    health:
      show-details: always
```

**要点**：

- **`exposure.include: "*"`**：暴露所有 Actuator Web 端点，本地调试便于查看 `/actuator/metrics`、`/actuator/health`；
- **安全风险**：生产环境暴露 `/actuator/env`、`/actuator/beans` 等可能泄露敏感信息，应只暴露 health/metrics/prometheus 等必要端点并加鉴权；
- **健康详情**：`show-details: always` 便于本地查看 circuitBreakers 等组件健康状态。

### 3.2 Resilience4j 指标机制

| 组件 | 作用 |
|---|---|
| `resilience4j-spring-boot2` | 自动配置 `CircuitBreakerRegistry`，注册 Micrometer 指标绑定 |
| `MicrometerResilience4JCustomizerConfiguration` | Spring Cloud CircuitBreaker 在存在 `MeterRegistry` 时把 `TaggedCircuitBreakerMetrics` 绑定到 Micrometer |
| `MeterRegistry` | Spring Boot Actuator 自动配置的指标注册表（如 SimpleMeterRegistry；引入 Prometheus 后为 PrometheusMeterRegistry） |
| 指标命名 | `resilience4j.circuitbreaker.calls`、`resilience4j.circuitbreaker.state`、`resilience4j.circuitbreaker.failure.rate`、`resilience4j.circuitbreaker.slow.call.rate` 等 |

**要点**：

- **请求指标**：`resilience4j.circuitbreaker.calls` 带 `kind`（successful/failed/not_permitted 等）与 `name` 标签，可统计成功/失败/超时；
- **状态指标**：`resilience4j.circuitbreaker.state` 表示 closed/open/half_open 状态；
- **失败率指标**：`resilience4j.circuitbreaker.failure.rate` 表示当前失败率百分比；
- **可视化路径**：加入 `micrometer-registry-prometheus` 后 `/actuator/prometheus` 可直接被 Prometheus 抓取，Grafana 展示等同 Hystrix Dashboard 的看板。

### 辅助配置

| 配置 | 说明 |
|---|---|
| `management.endpoint.health.show-details: always` | 展示健康组件详情（本地调试） |
| `order/server/pom.xml` | 已有 `spring-boot-starter-actuator`；未额外添加 Prometheus 依赖 |

**对象转换**：无业务对象转换；Micrometer 将 Resilience4j 指标以带标签的计量器（Counter/Gauge）形式暴露为文本/JSON。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 可观测性是容错的闭环 | 只有看到失败率、超时、熔断状态，才能调优降级/熔断阈值 |
| 指标统一接入 Micrometer | Resilience4j 与 Spring Boot Actuator 指标体系统一，便于对接 Prometheus/Grafana |
| Hystrix Dashboard 已过时 | Spring Cloud 2020 移除 Hystrix 全家桶，新项目使用 Resilience4j 指标方案 |
| 端点暴露需最小化 | 本地可全量暴露，生产必须收敛并鉴权 |

## 5. 已知问题 / 风险

- **缺少可视化面板**：本项目只暴露了 Actuator 指标 JSON，没有 Grafana/Spring Boot Admin 面板，不如课程 Hystrix Dashboard 直观。
- **未接入 Prometheus**：未引入 `micrometer-registry-prometheus`，无法直接被抓取与长期存储。
- **actuator 全量暴露**：`include: "*"` 在生产会造成敏感信息泄露与安全风险。
- **指标标签粒度**：默认仅按 circuitBreaker name 标签统计；缺少接口/实例维度标签，定位不够细。
- **演示接口的指标有限**：`/getProductInfoList` 只是演示；真实业务需要结合 Feign 调用与订单链路统一观察。
- **历史数据缺失**：Actuator 内存指标重启即丢失，无法做趋势分析与告警。

## 6. 建议改进方向

1. 引入 `micrometer-registry-prometheus`，开启 `/actuator/prometheus` 并配置 Prometheus 抓取与 Grafana Dashboard。
2. 生产收敛 actuator 暴露端点，增加认证/网络隔离。
3. 为指标添加应用/实例标签（如 `management.metrics.tags.application: order`），结合第 11 章 Sleuth 的 traceId 做链路排障。
4. 基于失败率、熔断打开次数配置告警规则，提前感知下游故障。
5. 将降级/熔断指标纳入统一监控平台，配合日志与追踪形成完整可观测性。
