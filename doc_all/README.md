# Spring Cloud 点餐项目 · 全项目文档

> 文档目录：`doc_all/`
> 基于仓库 `E:\springcloudmuke`（`master` 分支，已包含第 1~11 章全部实践内容）重新梳理生成
> 生成日期：2026-12-28

---

## 1. 文档说明

本目录是对整个点餐微服务项目的**全局性、系统性分析文档**。与各模块内部 `doc/`、`docs/guide/` 下按课程章节逐节编写的实操/函数分析文档不同，本目录从**项目整体视角**重新梳理：

- 项目有哪些模块、各自职责与依赖关系；
- 系统整体架构、请求入口与调用链路；
- 所有对外 HTTP 接口的清单与用法；
- 下单、库存扣减、消息通知、登录鉴权、服务容错、链路追踪等核心业务流程；
- 数据库表结构与实体映射；
- 配置中心、中间件与本地运行启动方式；
- 当前实现存在的问题、风险与改进方向。

## 2. 文档索引

| 文档 | 内容 |
|---|---|
| [01-项目总览与架构.md](01-项目总览与架构.md) | 项目背景、技术栈、模块总览、端口、总体架构图、模块依赖、启动顺序、版本适配 |
| [02-模块详解.md](02-模块详解.md) | 各模块（eurkea/client/config/config-repo/product/order/user/api-gateway）的目录结构、核心类、配置与职责 |
| [03-接口文档.md](03-接口文档.md) | 全部 HTTP 接口清单、参数/响应、网关访问路径、鉴权规则与 curl 示例 |
| [04-核心业务流程.md](04-核心业务流程.md) | 商品展示、下单同步流程、库存扣减与 MQ/Redis、订单完结、登录鉴权、网关过滤链、服务容错、链路追踪 |
| [05-数据库设计.md](05-数据库设计.md) | 5 张表结构、索引、ER 图、JPA 实体映射、示例数据与数据一致性风险 |
| [06-消息队列与异步机制.md](06-消息队列与异步机制.md) | RabbitMQ 原生用法、Spring Cloud Stream、productInfo 队列、Redis 库存缓存、异步扣库存分析 |
| [07-配置中心与运行部署.md](07-配置中心与运行部署.md) | Config Server/Client、config-repo 文件、本地/远程配置仓库、环境依赖、启动顺序、构建注意事项 |
| [08-服务治理与可观测性.md](08-服务治理与可观测性.md) | Eureka、Gateway、CircuitBreaker/Resilience4j、Sleuth+Zipkin、Actuator 指标 |
| [09-已知问题与改进建议.md](09-已知问题与改进建议.md) | 安全、一致性、性能、代码质量等问题的汇总与改进建议 |

## 3. 图表目录（`pic/`）

所有配图均由 Graphviz `.dot` 生成（`.dot` 源文件、`.png`、`.svg` 一并保存）：

| 文件 | 说明 | 引用位置 |
|---|---|---|
| `architecture.dot` | 系统总体架构图 | 01 |
| `module_dependencies.dot` | 模块依赖关系图 | 01 |
| `flow_order_create.dot` | 下单同步流程 | 04 |
| `flow_stock_mq_redis.dot` | 扣库存 → MQ → Redis 库存缓存流程 | 04、06 |
| `flow_auth_login.dot` | 买家/卖家登录与网关鉴权流程 | 04 |
| `flow_gateway_filter_chain.dot` | 网关过滤器链执行顺序 | 04、08 |
| `flow_fault_tolerance.dot` | CircuitBreaker/Resilience4j 容错与 Feign 降级流程 | 04、08 |
| `flow_tracing.dot` | Sleuth + Zipkin 链路追踪流程 | 04、08 |
| `er_diagram.dot` | 数据库 ER 图 | 05 |

## 4. 项目模块速览

| 模块 | 说明 | 端口 | 服务名 |
|---|---|---|---|
| `eurkea` | Eureka 注册中心 | 8761 | eureka（自身不注册） |
| `config` | Spring Cloud Config 配置中心（Git 后端） | 8081 | config |
| `client` | Eureka 客户端示例模块 | 8080（默认） | client |
| `product` | 商品服务（`common` / `client` / `server` 三模块） | 8080 | product |
| `order` | 订单服务（`client` / `common` / `server` 三模块） | 8082 | order |
| `user` | 用户服务（`server`） | 8083 | user |
| `api-gateway` | 基于 Spring Cloud Gateway 的服务网关 | 9000 | api-gateway |
| `config-repo` | 配置中心使用的配置文件本地副本 | - | - |

## 5. 本地中间件依赖

| 组件 | 默认地址 | 用途 |
|---|---|---|
| MySQL | `127.0.0.1:3306`，库 `SpringCloud_Sell` | 商品、订单、用户数据 |
| Redis | `localhost:6379` | 登录 token、商品库存缓存、网关鉴权 |
| RabbitMQ | `localhost:5672`（guest/guest） | 配置总线 Bus、`productInfo` 消息、Stream 示例消息 |
| Zipkin | `http://localhost:9411/` | 链路数据收集与展示（第 11 章） |

---

> 说明：本目录文档面向当前 `master` 分支代码现状编写，其中部分内容为课程演示代码（如 `ProductController.listForOrder` 中的 `Thread.sleep(2000)`、`HystrixController` 等），文档中已逐项标注其演示性质与风险。
