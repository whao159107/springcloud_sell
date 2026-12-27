# 服务追踪（下）理论分析

> 所属章节：第 11 章 服务跟踪 · 11-2 服务追踪（下）（理论小结）
> 对应分支：`fuwu_11.2`
> 相关文档：[服务追踪（下）](../docs/guide/service-tracing-lower.md)

---

## 1. 概述

- 内容定位：第 11 章小结与理论补充，回顾 Sleuth + Zipkin 集成步骤，介绍分布式追踪系统核心步骤、OpenTracing 标准、Span 事件类型（cs/cr/ss/sr）以及 Zipkin 架构与核心概念（traceId/spanId/parentId）。
- 核心结论：分布式追踪由“采集 → 存储 → 查询展示”三部分组成；Trace 是一棵由 Span 组成的调用树，通过 traceId/spanId/parentId 关联；OpenTracing 提供厂商中立的标准 API；Zipkin 基于 Dapper 模型实现采集、收集、存储与可视化。
- 核心区别：

| 维度 | 传统日志排查 | 分布式追踪（Sleuth + Zipkin） |
|---|---|---|
| 数据组织 | 各服务日志分散，无统一请求 ID | 同一 traceId 关联全链路 Span |
| 耗时定位 | 靠人工比对时间戳 | Span 时间轴直接展示每一跳耗时 |
| 调用关系 | 难以还原调用树 | parentId 还原调用树 |
| 标准化 | 各系统自定义 | OpenTracing / OpenTelemetry 标准 |

- 调用链事件示意：

```text
Client                              Server
  │ cs (Send Request) ──────────────> │ sr (Received)
  │                                   │ 业务处理
  │ cr (Received Response) <───────── │ ss (Send Response)
```

- 命令示例：本节为理论内容，无新增命令；Zipkin 启动与验证命令见 11-1。
- 限制条件：本节为理论小结，无代码改动；实际实现 Zipkin 支持多种传输与存储后端（内存/MySQL/Cassandra/Elasticsearch 等），课程仅演示默认内存模式。

## 2. 主流程图

### 2.1 Zipkin 架构（采集 → 传输 → 收集 → 存储 → 查询展示）

![Zipkin 架构](pic/ServiceTracing_lower_zipkinArch.svg)

### 2.2 一次调用的 Span 事件（cs / sr / ss / cr）

![Span 事件时间线](pic/ServiceTracing_lower_annotations.svg)

## 3. 主要概念分析

### 3.1 分布式追踪核心步骤

| 步骤 | 说明 | 关键点 |
|---|---|---|
| 数据采集 | 在客户端/服务端埋点，记录 Span（开始/结束时间、事件、标签），由 Reporter 异步上报 | 埋点应低侵入、低开销；当前主流通过字节码增强/拦截器自动完成 |
| 数据存储 | 接收并写入存储后端 | 需考虑吞吐、保留周期、索引（按 traceId/服务名/时间查询） |
| 查询展示 | 按条件查询 Trace 并展示调用树、时间轴、依赖关系 | 支持按耗时排序、按 traceId 精确查询、服务依赖分析 |

### 3.2 OpenTracing

- **定位**：CNCF 孵化项目，定义分布式追踪的开放标准 API；
- **优势**：
  - 与厂商解耦，业务代码面向标准 API，不绑定具体实现；
  - 生态覆盖 Zipkin、Jaeger、gRPC 等多种追踪系统/框架；
  - 跨语言 SDK，适合多语言微服务；
- **后续演进**：OpenTracing 与 OpenCensus 已合并演进为 **OpenTelemetry**，现为云原生可观测性事实标准（指标、日志、链路统一）。

### 3.3 Span 事件类型（Annotation）

| 事件 | 含义 | 在链路中的位置 |
|---|---|---|
| `cs` | Client Send：客户端发起请求 | 客户端 Span 起点 |
| `cr` | Client Received：客户端收到响应 | 客户端 Span 终点 |
| `sr` | Server Received：服务端收到请求 | 服务端 Span 起点 |
| `ss` | Server Send：服务端发送响应 | 服务端 Span 终点 |

- **客户端调用耗时** = `cr - cs`；
- **服务端处理耗时** = `ss - sr`（注：课程幻灯片写作 `sr - ss`，按时间先后顺序应为 `ss - sr`）；
- 通过 `sr - cs` 可估算网络传输耗时，`cr - ss` 为响应回传耗时。

### 3.4 Zipkin 架构

| 组件 | 职责 |
|---|---|
| Instrumented client / server（Reporter） | 在各服务埋点采集 Span 并通过 Transport 发送 |
| Non-instrumented server | 未埋点的服务，链路在两侧 Span 之间透传（不会产生自身 Span） |
| Transport | 上报传输通道（HTTP、Kafka、Scribe 等） |
| Collector | 接收上报数据，校验/转换（存储格式） |
| Storage / Database | 持久化存储 Span（内存、MySQL、Elasticsearch、Cassandra 等） |
| API | 提供查询接口（按 traceId、服务名、时间、耗时等） |
| UI | 展示调用链时间轴、依赖图等 |

### 3.5 关键概念

| 概念 | 说明 |
|---|---|
| traceId | 一次完整链路请求的唯一 ID，跨服务传播 |
| spanId | 单个 span（一次服务内操作/一次 RPC）的唯一 ID |
| parentId | 父 span 的 spanId，根 span 的 parentId 为空，由此形成调用树 |
| Span | 一次操作的记录：spanId、parentId、traceId、name、timestamp、duration、annotations、tags |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 三段式架构 | 采集（埋点+Reporter）、存储（Collector+Storage）、展示（API+UI） |
| 树形模型 | traceId 串起整条链路，spanId/parentId 表达父子调用关系 |
| 事件标注耗时 | cs/cr/ss/sr 精确拆解网络耗时与服务端处理耗时 |
| 标准化趋势 | OpenTracing → OpenTelemetry，避免厂商锁定 |
| 与容错监控互补 | 指标（第 10 章）+ 链路（第 11 章）+ 日志构成可观测性三大支柱 |

## 5. 已知问题 / 风险

- **数据传输与存储成本**：全量采集链路数据会带来较大网络与存储压力，需要采样与保留策略。
- **跨进程上下文丢失**：自定义线程池、异步回调、未接入追踪的中间件可能导致 traceId 断链，需要传递上下文。
- **隐私与安全**：Span 标签/事件可能包含请求参数等敏感信息，需脱敏并控制访问权限。
- **Zipkin 高可用**：Collector/Storage 单点或不可用会影响链路采集与查询，生产需集群化和持久化存储。
- **标准演进**：OpenTracing 已与 OpenCensus 合并为 OpenTelemetry，新项目应优先选择 OpenTelemetry。
- **文档中公式笔误**：服务端处理时间应为 `ss - sr`，使用课程公式时需注意。

## 6. 建议改进方向

1. 本地/测试环境使用全采样，生产按需采样（固定比例或动态采样）。
2. 为日志、MQ、异步线程池等补充上下文传播配置，保证 traceId 完整。
3. 生产使用持久化存储（Elasticsearch 等）与集群部署，设置数据保留周期。
4. 关注 OpenTelemetry 演进，评估从 Sleuth/Zipkin 迁移的路径。
5. 将链路数据与监控指标、告警关联，缩短故障定位时间。
