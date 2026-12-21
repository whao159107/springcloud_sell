# ClientController.getProductMsg 函数分析

> 所属类：`com.imooc.order.controller.ClientController`
> 功能：order 服务对外提供 `GET /getProductMsg`，内部用 `RestTemplate` 直连 `product` 服务的 `GET /msg`，记录并返回响应文本
> 相关文档：[product ServerController.msg 分析](../../product/doc/ServerController_msg分析.md) | [order 下单流程说明](../docs/order-create-flow.md)

---

## 1. 概述

- 函数定位：`HTTP GET /getProductMsg` → `ClientController.getProductMsg()` → `RestTemplate.getForObject()` → 远程 `product` 服务 `ServerController.msg()`
- 入口信息：
  - Controller 类路径：`com.imooc.order.controller.ClientController`（无类级 `@RequestMapping`）
  - 方法路径：`GET /getProductMsg`（`@GetMapping("/getProductMsg")`）
  - 请求参数：无
  - 返回类型：`String`，直接透传 product 服务返回的文本
- 核心区别：与类似方案的对比表

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 现有方案：`new RestTemplate()` 直连 URL | 每次请求新建 `RestTemplate`，硬编码 `http://localhost:8080/msg` | 演示“第一种方式”，代码最直观，不依赖注册中心即可调通 | 绕过 Eureka 服务发现；URI 写死主机与端口；每次新建实例无连接池；无超时配置与异常处理 |
| `@LoadBalanced RestTemplate` 按服务名调用 | 注入 Spring 管理的 `RestTemplate`，请求 `http://product/msg` | 利用服务发现与客户端负载均衡，主机端口可迁移 | 需配置 Bean 与 Eureka 注册，联调依赖注册中心 |
| OpenFeign 声明式客户端 | 定义 `@FeignClient(name = "product")` 接口 | 声明式调用、可读性好，便于统一超时与降级 | 需引入依赖并编写接口，教程后续步骤 |
| 走网关/API 路由转发 | 所有请求经网关转发 | 统一鉴权、限流与路由 | 本阶段尚未引入网关，成本较高 |

- 调用链：`ClientController.getProductMsg(#16-23)` → `RestTemplate.getForObject(#20)` → HTTP `GET http://localhost:8080/msg` → product 模块 `ServerController.msg(#13-16)`
- 命令示例：

```bash
curl http://localhost:8082/getProductMsg
# this is product' msg
```

- 限制条件：
  - `order` 服务监听 `8082`（`order/src/main/resources/application.yml`），需先启动 Eureka（`8761`）与本地 MySQL 才能启动 `order`（应用启动会初始化 JPA）；
  - `product` 服务必须运行在 `8080` 端口（当前 `product/src/main/resources/application.yml` 配置为 `8080`），且 `order` 所在主机能访问该地址；
  - 若 `product` 未启动或端口不一致，`RestTemplate` 抛出 `RestClientException`，本方法未捕获，接口返回 HTTP 500；
  - 返回值是 product 的原始字符串，不经过 `ResultVOUtil` 统一封装。

## 2. 主流程图

### 2.1 ClientController.getProductMsg 主流程

![ClientController.getProductMsg 主流程](pic/ClientController_getProductMsg.svg)

### 2.2 跨服务分层调用架构

![order → product 跨服务调用架构](pic/ClientController_layered.svg)

## 3. 主要函数分析

> 说明：`order` 模块未建立 `.codegraph` 索引，调用关系通过 `Read` 阅读源码梳理。本接口在 order 侧只有 Controller 一层，无 Service / Repository 调用；跨服务调用 product 的 Controller。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `ClientController.getProductMsg()` | 是 | 展开分析 | HTTP 入口，发起远程调用、记录日志并返回 |
| `RestTemplate.getForObject()` | 是 | 展开分析（说明） | 发起 HTTP GET 并反序列化为指定类型，含远程 IO 与异常路径 |
| `ServerController.msg()`（product 模块） | 是 | 展开分析（跨服务说明） | 远程被调用方，返回固定字符串 |
| `RestTemplate` 构造器 | 否 | 汇总表格 | 每次请求新建实例，初始化默认消息转换器 |
| `Logger.info()` | 否 | 汇总表格 | Lombok `@Slf4j` 生成的 SLF4J 日志方法 |

### 3.1 ClientController.getProductMsg（16-23）

所属类 `com.imooc.order.controller.ClientController`（12-24）：`@RestController`、`@Slf4j`，无类级路径映射与字段注入。

```java
@GetMapping("/getProductMsg")
public String getProductMsg() {
    //1.第一种方式
    RestTemplate restTemplate = new RestTemplate();
    String response = restTemplate.getForObject("http://localhost:8080/msg", String.class);
    log.info("response={}", response);
    return response;
}
```

**要点**：

- **入口映射**：无类级 `@RequestMapping`，方法级 `@GetMapping("/getProductMsg")` 即完整路径 `/getProductMsg`。
- **服务内新建客户端**：`new RestTemplate()` 在每次请求时创建新实例，未交给 Spring 容器管理，也不带 `@LoadBalanced`，因此不经过 Eureka / Ribbon 服务发现。
- **硬编码目标地址**：请求 URL 固定为 `http://localhost:8080/msg`，与 product 服务当前配置端口一致；若 product 改端口或部署到其他主机则失效。
- **同步阻塞调用**：`getForObject(url, String.class)` 同步发起 HTTP GET，将响应体按 `String` 反序列化；默认使用 `SimpleClientHttpRequestFactory`，未设置连接/读取超时。
- **无异常处理**：目标服务不可达、返回非 2xx 或超时时抛出 `RestClientException`（如 `ResourceAccessException`），方法未捕获，异常向上冒泡由 Spring Boot 默认错误处理返回 500。
- **日志与透传**：`log.info("response={}", response)` 记录远程返回文本后原样返回，不进行任何转换或包装。
- **注释意图**：`//1.第一种方式` 表明这是教程中多种服务调用方式的第 1 种（Eureka + RestTemplate / Feign 为后续方式）。

### 3.2 RestTemplate.getForObject（框架方法，第 20 行调用）

**要点**：

- **方法签名**：`<T> T getForObject(String url, Class<T> responseType, Object... uriVariables)`，内部执行 `GET` 并直接返回反序列化后的响应体。
- **远程 IO**：在调用线程内发起同步 HTTP 请求，耗时取决于 product 服务响应与网络。
- **异常路径**：连接拒绝、DNS 失败、超时 → `ResourceAccessException`；4xx/5xx → `HttpClientErrorException` / `HttpServerErrorException`（均为 `RestClientException` 子类）。
- **消息转换**：目标类型 `String.class` 由 `StringHttpMessageConverter` 处理，读取响应体文本。

### 3.3 ServerController.msg（product 模块，跨服务引用，13-16）

product 模块 `com.imooc.product.controller.ServerController` 的 `GET /msg` 方法，直接返回常量 `"this is product' msg"`，详见 [product ServerController.msg 分析](../../product/doc/ServerController_msg分析.md)。它是本函数远程调用的目标，返回纯文本，不经 `ResultVO` 封装。

### 辅助函数

| 函数 | 说明 |
|---|---|
| `RestTemplate()` 构造器 | 创建默认配置的 `RestTemplate`，注册默认消息转换器 |
| `Logger.info(String, Object)` | Lombok `@Slf4j` 生成，打印 `response=...` 日志 |
| `OrderApplication.main()` | Spring Boot 启动入口 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 跨服务调用演示 | 验证 order → product 的 HTTP 调用链路，属于“第一种方式”（RestTemplate 直连） |
| 不依赖 Service 层 | 控制器内直接发起远程调用并返回，无业务逻辑，属于演示接口 |
| 目标地址与端口强耦合 | 写死 `localhost:8080`，与 product 当前 `server.port: 8080` 对应 |
| 原始文本透传 | 直接返回 `String`，未封装 `ResultVO`，与正式接口风格不同 |
| 使用 `@Slf4j` | 记录调用结果，便于确认远程调用是否成功 |

## 5. 已知问题 / 风险

- **未使用服务发现**：虽然 order 已引入 Eureka Client 并注册，但调用仍硬编码 `localhost:8080`，未利用服务名 `product` 做负载均衡，服务扩容或端口变化时需改代码。
- **每次请求新建 RestTemplate**：无连接池复用，频繁调用会产生额外建连开销；且实例内无连接/读取超时配置，目标服务卡住时调用线程会长时间阻塞。
- **无超时与异常处理**：`RestClientException` 未被捕获，product 未启动时接口直接返回 500 且无友好提示；失败路径无降级或重试。
- **端口冲突风险**：`product` 当前配置 `8080`，而 `client` 模块文档默认也为 `8080`，且部分 product 文档仍写 `8081`，同时启动可能冲突，导致本函数调用目标不明确。
- **返回值类型不一致**：正式接口返回 `ResultVO`，本接口返回裸 `String`，且 product 返回值含单引号 `this is product' msg`，前端/调用方解析时容易混淆。
- **注释“第一种方式”未闭环**：`//1.第一种方式` 说明后续应有第 2、3 种方式（如 `@LoadBalanced RestTemplate`、Feign），当前仅有第一种，代码中无对应分支或 TODO 标记。

## 6. 建议改进方向

1. 将 `RestTemplate` 注册为 Spring Bean（`@Bean` + `RestTemplateBuilder` 设置 connect/read timeout），避免每次请求 `new`。
2. 为 RestTemplate 添加 `@LoadBalanced`，调用地址改为 `http://product/msg`，通过 Eureka 服务名访问并支持负载均衡。
3. 增加异常处理（`try/catch RestClientException` 或 `@ControllerAdvice`），失败时返回统一 `ResultVO` 错误码而非默认 500。
4. 统一端口规划：将 product 改回 `8081`（或修改 client 端口）并同步修正所有文档与 `ClientController` 中的 URL 常量，避免硬编码漂移。
5. 后续教程步骤中补充第二种方式（注入 `@LoadBalanced RestTemplate`）和第三种方式（Feign），并保留注释编号便于对照。
6. 若该接口长期保留，将其返回值封装为 `ResultVO<String>` 或迁入专门的调试/探活端点。
