# 服务网关和 Zuul

> 分支：`wangguan_8.1`
> 对应课程：第 8 章 服务网关 · 8-1 服务网关和Zuul（理论，无代码改动）
> 相关文档：[服务网关与 Zuul 理论分析](../doc/ServiceGatewayAndZuul理论分析.md)

## 1. 为什么需要网关服务

微服务拆分后，客户端如果直接调用各个服务（product、order 等），会带来一系列问题：

- 客户端需要维护每个微服务的地址与协议；
- 鉴权、限流、日志、监控等公共逻辑在每个服务里重复实现；
- 服务拆分、合并或地址变化都会影响客户端；
- 跨域、HTTPS 等在客户端与多个服务之间难以统一处理。

引入网关后，客户端只与网关交互，由网关统一完成路由转发与公共处理：

```text
无网关：客户端 ──> product / order / ...（直连多个服务）
有网关：客户端 ──> api-gateway ──> product / order / ...
```

## 2. 服务网关的要素

- **稳定性、高可用**：网关是所有流量的入口，必须避免单点；
- **安全性**：统一鉴权、Token 校验、黑白名单、HTTPS 卸载；
- **性能、并发性**：多一跳转发，吞吐与延迟要可控（异步/非阻塞模型更优）；
- **扩展性**：通过过滤器/插件机制方便地增加限流、日志、监控等能力。

## 3. 常用的网关方案

| 方案 | 说明 |
|---|---|
| Nginx + Lua | 基于 Nginx 与 Lua 脚本扩展（如 OpenResty），性能好，偏运维/基础设施层 |
| Kong | 基于 Nginx + Lua 的 API 网关，插件生态丰富，支持鉴权、限流、日志等 |
| Tyk | Go 语言实现的 API 网关，支持 API 管理、分析与限流 |
| Spring Cloud Zuul | Netflix 开源的 JVM 网关，与 Spring Cloud 体系（Eureka、Config 等）集成紧密 |

点餐项目示例：微信小程序/浏览器 → Nginx（统一入口）→ 后端服务。

## 4. Zuul 的特点

- **路由 + 过滤器 = Zuul**；
- **核心是一系列的过滤器**，路由转发本身也是由过滤器完成。

Zuul 提供四种过滤器 API：

| 类型 | 作用 | 典型场景 |
|---|---|---|
| 前置（Pre） | 在路由转发之前执行 | 鉴权、限流、参数校验与调整 |
| 路由（Route） | 负责把请求转发到目标服务 | 动态路由、负载均衡 |
| 后置（Post） | 请求转发完成、返回响应前执行 | 统计、日志、响应头处理 |
| 错误（Error） | 上述阶段抛出异常时执行 | 统一异常处理、降级返回 |

请求生命周期：`HTTP Request → Pre 过滤器 → Route 过滤器（转发到源服务）→ Post 过滤器 → HTTP Response`；任意阶段出错会进入 Error 过滤器。

## 5. 本项目适配说明

本项目使用 **Spring Boot 2.5.3 + Spring Cloud 2020.0.6**。Spring Cloud 2020.0.x 已不再提供 Netflix Zuul（`spring-cloud-starter-netflix-zuul` 在 Hoxton 之后移除），因此 8-2、8-3 的实操使用其官方继任者 **Spring Cloud Gateway** 落地，概念与配置对照如下：

| Zuul（课程） | Spring Cloud Gateway（本项目） |
|---|---|
| 模块 `api-gateway`，启动类加 `@EnableZuulProxy` | 模块 `api-gateway`，引入 `spring-cloud-starter-gateway` 自动配置，无需代理注解 |
| `zuul.routes.<name>.path` + `serviceId` | `spring.cloud.gateway.routes[].predicates: Path=...` + `uri: lb://<serviceId>` |
| `zuul.ignored-patterns` 排除路径 | Gateway 无此配置，使用自定义 `GlobalFilter` 实现（见 8-2） |
| `zuul.sensitiveHeaders` 默认剥离 Cookie 等 | Gateway 默认透传所有请求头（仅剥除 hop-by-hop 头），见 8-3 |
| `ZuulConfig` + `@RefreshScope` 的 `ZuulProperties` | `GatewayProperties` 重新绑定 + `RefreshRoutesEvent` 刷新路由缓存，见 8-3 |

8-1 为理论视频，本分支仅新增文档；代码从 `wangguan_8.2` 开始。
