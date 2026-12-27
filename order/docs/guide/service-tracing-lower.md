# 服务追踪（下）

> 分支：`fuwu_11.2`
> 对应课程：第 11 章 服务跟踪 · 11-2 服务追踪（下）（理论小结，无代码改动）
> 相关文档：[服务追踪（下）理论分析](../doc/ServiceTracing_lower理论分析.md) | [服务追踪（上）](service-tracing-upper.md)

## 1. 集成步骤回顾

接入 Spring Cloud Sleuth + Zipkin 的三步：

1. **引入依赖**：`spring-cloud-starter-sleuth` + `spring-cloud-sleuth-zipkin`（详见 [服务追踪（上）](service-tracing-upper.md)）；
2. **启动 Zipkin Server**：`docker run -d -p 9411:9411 openzipkin/zipkin`；
3. **配置参数**：`spring.zipkin.base-url`、采样率 `spring.sleuth.sampler.probability`。

## 2. 分布式追踪系统的核心步骤

| 步骤 | 说明 | Zipkin 对应组件 |
|---|---|---|
| 数据采集 | 各服务埋点收集调用数据（Span），通过异步传输上报 | Instrumented client/server Reporter → Transport |
| 数据存储 | 收集到的链路数据持久化 | Collector → Storage / Database |
| 查询展示 | 按 traceId、服务名、时间范围等条件查询并可视化调用链 | API + UI |

## 3. OpenTracing

- **OpenTracing** 是 CNCF（云原生计算基金会）下的分布式追踪规范/API；
- 优势：
  - **厂商中立、统一 API**：应用只依赖 OpenTracing API，底层可替换实现；
  - **生态广泛**：Zipkin、Jaeger、Uber Tracer、gRPC 等都有集成/实现；
  - **跨语言**：提供多语言 SDK，便于多语言微服务统一追踪。
- 与 Spring Cloud Sleuth 的关系：Sleuth 提供对 OpenTracing 等标准的适配/桥接能力，业务代码可面向标准 API 编写。

## 4. Annotation 事件类型

一次 RPC 调用在链路中会记录 4 类关键事件（Annotation）：

| 事件 | 全称 | 含义 |
|---|---|---|
| `cs` | Client Send | 客户端发起请求的时间 |
| `cr` | Client Received | 客户端收到响应（处理完请求）的时间 |
| `sr` | Server Received | 服务端收到客户端请求的时间 |
| `ss` | Server Send | 服务端处理完逻辑、发出响应的时间 |

计算公式：

```text
客户端调用时间 = cr - cs   （包含网络传输 + 服务端处理 + 响应回传）
服务端处理时间 = ss - sr   （服务端收到请求到发出响应之间的处理耗时）
```

> 说明：课程幻灯片写“服务端处理时间 = sr - ss”，按事件时间先后实际应为 `ss - sr`；本文档按正确的时间差说明。

## 5. Zipkin

- **设计来源**：基于 Google Dapper 论文，由 Twitter 开源；
- **核心架构**：

```text
Instrumented client / server (Reporter)
        │ Transport（HTTP / Kafka / Scribe 等）
        ▼
┌────────────── Zipkin ──────────────┐
│ Collector ──> Storage ──> Database │
│                  ▲                 │
│ UI <── API <─────┘                 │
└────────────────────────────────────┘
```

- **几个关键概念**：

| 概念 | 说明 |
|---|---|
| `traceId` | 一条完整请求链路的唯一标识，一次追踪中所有 Span 共享 |
| `spanId` | 单个 Span（服务/操作）的唯一标识 |
| `parentId` | 父 Span 的 spanId，用于构建调用树（根 Span 无 parentId） |

## 6. 本节涉及文件

本节为理论小结视频，无代码改动；相关实践文件见 [服务追踪（上）](service-tracing-upper.md)。
