# Zuul：路由和高可用小结

> 分支：`wangguan_8.4`
> 对应课程：第 8 章 服务网关 · 8-4 Zuul：路由和高可用小结（理论，无代码改动）
> 相关文档：[Zuul 路由与高可用小结分析](../doc/GatewayHaSummary分析.md) | [Zuul：Cookie 和动态路由](zuul-cookie-dynamic-route.md)

## 1. Zuul 的特点回顾

- **路由 + 过滤器 = Zuul**；
- **核心是一系列的过滤器**：Pre / Route / Post / Error 四类过滤器构成请求处理链。

## 2. 典型应用场景

| 过滤器阶段 | 场景 | 说明 |
|---|---|---|
| 前置（Pre） | 限流 | 在请求转发前限制访问频率，保护后端服务 |
| 前置（Pre） | 鉴权 | 统一校验 Token / 登录态，未通过直接返回，不转发下游 |
| 前置（Pre） | 参数校验调整 | 校验必填参数、统一调整参数后再转发 |
| 后置（Post） | 统计 | 统计接口耗时、调用量、成功率 |
| 后置（Post） | 日志 | 记录访问日志、响应信息 |

## 3. Zuul 的高可用

网关是所有流量的入口，**不能是单点**。高可用方案：

1. **多个 Zuul 节点注册到 Eureka Server**：网关本身作为 Eureka 客户端启动多个实例，服务名相同（如 `api-gateway`）；
2. **Nginx 和 Zuul“混搭”**：Nginx 部署在最前面做负载均衡（可选 HTTPS 卸载、静态资源），将请求分发到多个 Zuul 节点；
   Zuul 节点再从 Eureka 发现后端微服务并转发。

```text
客户端 → Nginx（负载均衡）→ Zuul 节点 1 / Zuul 节点 2 ...（注册到 Eureka）→ 后端微服务
```

高可用带来的注意点：

- 网关实例无状态，会话/登录态不要保存在网关本地内存；
- 多个网关实例的路由配置要一致（集中配置中心 + 动态刷新）；
- 网关自身需要监控与健康检查，Nginx 只转发健康实例。

## 4. 本项目实现说明

本项目使用 Spring Cloud Gateway 替代 Zuul，但其高可用部署方式与课程完全一致：

- `api-gateway` 通过 `spring-cloud-starter-netflix-eureka-client` 以服务名 `api-gateway` 注册到 Eureka；
- 可启动多个实例（例如分别使用 `--server.port=9000`、`--server.port=9001`）模拟多节点；
- 在 Eureka 控制台（`http://localhost:8761`）应能看到 `API-GATEWAY` 的多个实例；
- 生产环境在最前面加 Nginx 做四层/七层负载均衡，即课程所说的 “Nginx 和 Zuul（Gateway）混搭”。

8-4 为理论小结视频，本分支无代码改动；下一章（第 9 章 Zuul 综合使用）将基于网关实现 Pre/Post 过滤器、限流、鉴权等实践。
