# hystrix-dashboard

> 分支：`fuwu_10.7`
> 对应课程：第 10 章 服务容错 · 10-7 hystrix-dashboard
> 相关文档：[断路器指标与监控分析](../doc/HystrixDashboard分析.md) | [feign-hystrix 的使用](feign-circuitbreaker.md)

## 1. 课程做法（Hystrix Dashboard）

1. `order/server/pom.xml` 增加依赖：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-netflix-hystrix</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-netflix-hystrix-dashboard</artifactId>
</dependency>
```

2. `OrderApplication` 增加 `@EnableHystrixDashboard`（以及 `@EnableCircuitBreaker`）；
3. 启动 order 后访问 `http://localhost:8082/hystrix`，在输入框填写 Hystrix Stream 地址：
   - Boot 1.x：`http://localhost:8082/hystrix.stream`
   - Boot 2.x（开启 actuator）：`http://localhost:8082/actuator/hystrix.stream`
4. 点击 Monitor Stream，先调用几次 `/getProductInfoList` 触发调用，页面展示：
   - Circuit（断路状态、请求量、错误率、失败/超时/被拒绝数量）；
   - Thread Pools（线程池使用情况、队列等）。

## 2. 本项目适配说明

本项目 Spring Boot 2.5.3 + Spring Cloud 2020.0.6 中 **Netflix Hystrix 与 Hystrix Dashboard 已被移除**，`spring-cloud-starter-netflix-hystrix-dashboard` 不可用。因此不再接入 Hystrix Dashboard，改为使用 **Resilience4j + Actuator + Micrometer** 暴露容错指标：

1. 依赖：10-2 已引入 `spring-cloud-starter-circuitbreaker-resilience4j`（内含 `resilience4j-spring-boot2`、Micrometer 指标支持）；order/server 已有 `spring-boot-starter-actuator`；
2. 在 `order/server/src/main/resources/bootstrap.yml` 暴露 actuator 端点：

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

3. 通过 Actuator 查看容错指标：

| 能力 | 地址（示例） | 说明 |
|---|---|---|
| 健康检查 | `GET http://localhost:8082/actuator/health` | 包含 `circuitBreakers` 健康状态（若组件启用） |
| 指标列表 | `GET http://localhost:8082/actuator/metrics` | 查找 `resilience4j.circuitbreaker.*` 指标 |
| 断路器调用指标 | `GET http://localhost:8082/actuator/metrics/resilience4j.circuitbreaker.calls` | 记录成功/失败/超时调用次数与耗时 |
| 断路器状态 | `GET http://localhost:8082/actuator/metrics/resilience4j.circuitbreaker.state` | 当前状态（closed/open/half_open 等） |
| 失败率 | `GET http://localhost:8082/actuator/metrics/resilience4j.circuitbreaker.failure.rate` | 当前失败率 |

> 说明：具体指标名随 Resilience4j 版本略有差异，以 `/actuator/metrics` 返回列表为准。

4. 生产推荐的可视化方案：
   - **Micrometer + Prometheus + Grafana**：引入 `micrometer-registry-prometheus`，访问 `/actuator/prometheus`，Grafana 展示断路器状态、失败率、超时次数；
   - **Spring Boot Admin**：集中展示各服务健康与指标；
   - **Resilience4j 监控面板**（社区/企业方案）：功能对应原 Hystrix Dashboard。

## 3. 测试

前置：Eureka、Config、product、order（8082）启动。

```bash
# 1. 触发一些被保护的调用（偶数成功 / 奇数超时）
for n in 1 2 3 4; do curl "http://localhost:8082/getProductInfoList?number=$n"; echo; done

# 2. 查看健康状态中的断路器部分
curl "http://localhost:8082/actuator/health"

# 3. 查看可用的 resilience4j 指标
curl "http://localhost:8082/actuator/metrics" | grep -o "resilience4j[^\"]*"

# 4. 查看断路器调用次数指标
curl "http://localhost:8082/actuator/metrics/resilience4j.circuitbreaker.calls"
```

## 4. 课程 Hystrix Dashboard 与本项目方案对照

| 能力 | 课程 Hystrix Dashboard | 本项目 Actuator + Micrometer（Resilience4j） |
|---|---|---|
| 依赖 | `spring-cloud-starter-netflix-hystrix-dashboard` | `spring-cloud-starter-circuitbreaker-resilience4j` + actuator |
| 开启注解 | `@EnableHystrixDashboard` | 无需注解，自动配置 |
| 指标端点 | `/actuator/hystrix.stream` | `/actuator/metrics`、`/actuator/health`（以及 Prometheus 集成） |
| 可视化 | 访问 `/hystrix` 面板 | Grafana / Spring Boot Admin 等 |
| 迁移说明 | Spring Cloud 2020.0.x 已移除 | 使用 Resilience4j + Micrometer 方案 |

## 5. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `order/server/src/main/resources/bootstrap.yml` | 新增 `management.endpoints.web.exposure` 与健康详情配置 |
