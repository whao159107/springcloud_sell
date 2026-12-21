# ClientController.getProductMsg 函数分析

> 所属类：`com.imooc.order.controller.ClientController`
> 功能：order 服务对外提供 `GET /getProductMsg`，通过 `LoadBalancerClient` 按应用名 `PRODUCT` 获取 product 服务实例地址，再用 `RestTemplate` 调用 `GET /msg`，记录并返回响应文本
> 相关文档：[product ServerController.msg 分析](../../product/doc/ServerController_msg分析.md) | [order 下单流程说明](../docs/order-create-flow.md)

---

## 1. 概述

- 函数定位：`HTTP GET /getProductMsg` → `ClientController.getProductMsg()` → `LoadBalancerClient.choose("PRODUCT")` → `RestTemplate.getForObject()` → 远程 `product` 服务 `ServerController.msg()`
- 入口信息：
  - Controller 类路径：`com.imooc.order.controller.ClientController`（无类级 `@RequestMapping`）
  - 方法路径：`GET /getProductMsg`（`@GetMapping("/getProductMsg")`）
  - 请求参数：无
  - 返回类型：`String`，直接透传 product 服务返回的文本
- 核心区别：与类似方案的对比表

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 方式 1：`new RestTemplate()` 直连 URL（已注释） | 每次请求新建 `RestTemplate`，硬编码 `http://localhost:8080/msg` | 最直观，不依赖注册中心即可调通 | 绕过 Eureka 服务发现；URI 写死主机与端口；每次新建实例无连接池；无超时与异常处理 |
| 现有方案（方式 2）：`LoadBalancerClient` 选实例 + `RestTemplate` | 注入 `LoadBalancerClient`，`choose("PRODUCT")` 获取 `ServiceInstance`，拼接 `http://host:port/msg` 再调用 | 使用应用名而非固定地址，实例迁移/扩缩容无需改代码，具备客户端负载均衡 | 仍需手动拼接 URL、手动创建 `RestTemplate`；`choose` 返回 `null` 时未判空；无超时与异常处理 |
| `@LoadBalanced RestTemplate` 按服务名调用 | 注入 Spring 管理的 `@LoadBalanced RestTemplate`，请求 `http://product/msg` | 由拦截器完成服务名解析与负载均衡，代码最简 | 需配置 Bean，依赖 Spring Cloud LoadBalancer 自动装配 |
| OpenFeign 声明式客户端 | 定义 `@FeignClient(name = "product")` 接口 | 声明式调用、可读性好，便于统一超时与降级 | 需引入依赖并编写接口，教程后续步骤（代码中 `//3.` 占位） |

- 调用链：`ClientController.getProductMsg(#20-35)` → `LoadBalancerClient.choose("PRODUCT")` → `ServiceInstance.getHost()/getPort()` → `RestTemplate.getForObject(url, String.class)` → HTTP `GET http://<product实例>:<port>/msg` → product 模块 `ServerController.msg(#13-16)`
- 命令示例：

```bash
curl http://localhost:8082/getProductMsg
# this is product' msg
```

- 限制条件：
  - `order` 服务监听 `8082`（`order/src/main/resources/application.yml`），需先启动 Eureka（`8761`）与本地 MySQL 才能启动 `order`（应用启动会初始化 JPA）；
  - `product` 服务需已注册到 Eureka（服务名 `product`），`choose("PRODUCT")` 才能取到实例，实例端口以注册信息为准；
  - 若 Eureka 中没有可用实例，`choose` 返回 `null`，后续访问 `serviceInstance.getHost()` 抛 `NullPointerException`；
  - 若目标实例不可达或响应超时，`RestTemplate` 抛 `RestClientException`，本方法未捕获，接口返回 HTTP 500；
  - 返回值是 product 的原始字符串，不经过 `ResultVOUtil` 统一封装。

## 2. 主流程图

### 2.1 ClientController.getProductMsg 主流程

![ClientController.getProductMsg 主流程](pic/ClientController_getProductMsg.svg)

### 2.2 跨服务分层调用架构

![order → product 跨服务调用架构](pic/ClientController_layered.svg)

## 3. 主要函数分析

> 说明：`order` 模块未建立 `.codegraph` 索引，调用关系通过 `Read` 阅读源码梳理。本接口在 order 侧只有 Controller 一层，无 Service / Repository 调用；跨服务调用 product 的 Controller。

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `ClientController.getProductMsg()` | 是 | 展开分析 | HTTP 入口，含服务实例选取、URL 拼接、远程调用与日志 |
| `LoadBalancerClient.choose()` | 是 | 展开分析（说明） | 按应用名从注册中心实例列表选取一个实例，可返回 `null` |
| `RestTemplate.getForObject()` | 是 | 展开分析（说明） | 发起 HTTP GET 并反序列化为指定类型，含远程 IO 与异常路径 |
| `ServerController.msg()`（product 模块） | 是 | 展开分析（跨服务说明） | 远程被调用方，返回固定字符串 |
| `ServiceInstance.getHost()` / `getPort()` | 否 | 汇总表格 | 纯 getter，取实例主机与端口 |
| `String.format()` | 否 | 汇总表格 | JDK 字符串格式化拼接 URL |
| `RestTemplate` 构造器 | 否 | 汇总表格 | 每次请求新建实例，初始化默认消息转换器 |
| `Logger.info()` | 否 | 汇总表格 | Lombok `@Slf4j` 生成的 SLF4J 日志方法 |

### 3.1 ClientController.getProductMsg（20-35）

所属类 `com.imooc.order.controller.ClientController`（14-36）：`@RestController`、`@Slf4j`，无类级路径映射；通过 `@Autowired` 注入 `LoadBalancerClient`（17-18）。

```java
@GetMapping("/getProductMsg")
public String getProductMsg() {
    //1.第一种方式(直接使用restTemplate, url写死)
    //RestTemplate restTemplate = new RestTemplate();
    //String response = restTemplate.getForObject("http://localhost:8080/msg", String.class);

    //2. 第二种方式(利用loadBalancerClient通过应用名获取url, 然后再使用)
    RestTemplate restTemplate = new RestTemplate();
    ServiceInstance serviceInstance = loadBalancerClient.choose("PRODUCT");
    String url = String.format("http://%s:%s", serviceInstance.getHost(), serviceInstance.getPort()) + "/msg";
    String response = restTemplate.getForObject(url, String.class);

    //3.

    log.info("response={}", response);
    return response;
}
```

**要点**：

- **入口映射**：无类级 `@RequestMapping`，方法级 `@GetMapping("/getProductMsg")` 即完整路径 `/getProductMsg`。
- **第一种方式已注释**：`new RestTemplate()` + 写死 `http://localhost:8080/msg` 的代码保留为注释，便于对照教程；因变量名与第二种方式重复，不注释无法通过编译。
- **注入 `LoadBalancerClient`**：字段 `loadBalancerClient` 由 Spring Cloud LoadBalancer 自动配置提供（`spring-cloud-starter-loadbalancer` 随 Eureka Client 传递引入），用于按服务名选取实例。
- **按应用名获取实例**：`loadBalancerClient.choose("PRODUCT")` 传入大写应用名 `PRODUCT`（对应 product 服务 `spring.application.name: product` 在注册中心的列表），返回一个 `ServiceInstance`；若无可用实例则返回 `null`，代码未判空。
- **动态拼接 URL**：`String.format("http://%s:%s", serviceInstance.getHost(), serviceInstance.getPort()) + "/msg"` 用实例的 host、port 拼出目标地址，不再依赖写死的 `localhost:8080`。
- **服务内新建客户端**：`new RestTemplate()` 每次请求创建新实例，未交给 Spring 容器管理，也无 `@LoadBalanced`；`getForObject(url, String.class)` 同步发起 HTTP GET 并将响应体按 `String` 反序列化，默认工厂未设置连接/读取超时。
- **无异常处理**：实例为 `null` 抛 `NullPointerException`；目标不可达、非 2xx 或超时抛 `RestClientException`，方法均未捕获，异常冒泡由 Spring Boot 默认错误处理返回 500。
- **日志与透传**：`log.info("response={}", response)` 记录远程返回文本后原样返回，不进行任何转换或包装。
- **第三种方式占位**：`//3.` 为后续教程方式（如 Feign）预留。

### 3.2 LoadBalancerClient.choose（框架方法，第 27 行调用）

**要点**：

- **职责**：`ServiceInstance choose(String serviceId)` 从负载均衡器管理的实例列表中按策略（默认轮询）选出一个实例，取不到时返回 `null`。
- **实例来源**：Spring Cloud LoadBalancer 通过 `DiscoveryClient`（本模块为 Eureka Client）拉取服务注册实例，因此 `product` 必须先注册到 Eureka。
- **服务名大小写**：`serviceId` 传入 `"PRODUCT"`；Eureka 默认以大写应用名存储，若取不到实例可核对注册中心中的服务名与代码常量是否一致。
- **无远程 IO 异常**：调用本身不发起业务请求，但依赖本地缓存的注册实例列表。

### 3.3 RestTemplate.getForObject（框架方法，第 30 行调用）

**要点**：

- **方法签名**：`<T> T getForObject(String url, Class<T> responseType, Object... uriVariables)`，内部执行 `GET` 并直接返回反序列化后的响应体。
- **远程 IO**：在调用线程内对选中的 `host:port` 发起同步 HTTP 请求，耗时取决于 product 服务响应与网络。
- **异常路径**：连接拒绝、DNS 失败、超时 → `ResourceAccessException`；4xx/5xx → `HttpClientErrorException` / `HttpServerErrorException`（均为 `RestClientException` 子类）。
- **消息转换**：目标类型 `String.class` 由 `StringHttpMessageConverter` 处理，读取响应体文本。

### 3.4 ServerController.msg（product 模块，跨服务引用，13-16）

product 模块 `com.imooc.product.controller.ServerController` 的 `GET /msg` 方法，直接返回常量 `"this is product' msg"`，详见 [product ServerController.msg 分析](../../product/doc/ServerController_msg分析.md)。它是本函数远程调用的目标，返回纯文本，不经 `ResultVO` 封装。

### 辅助函数

| 函数 | 说明 |
|---|---|
| `ServiceInstance.getHost()` / `getPort()` | 取选中实例的主机名与端口，纯 getter |
| `String.format(String, Object...)` | JDK 字符串格式化，拼接 `http://host:port` |
| `RestTemplate()` 构造器 | 创建默认配置的 `RestTemplate`，注册默认消息转换器 |
| `Logger.info(String, Object)` | Lombok `@Slf4j` 生成，打印 `response=...` 日志 |
| `OrderApplication.main()` | Spring Boot 启动入口 |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 跨服务调用演示（方式 2） | 在方式 1（写死 URL）基础上，改用 `LoadBalancerClient` 按应用名获取实例，是 Eureka 服务发现的典型用法 |
| 不依赖 Service 层 | 控制器内直接发起远程调用并返回，无业务逻辑，属于演示接口 |
| 地址动态获取 | URL 由 `ServiceInstance` 的 host/port 拼出，product 实例迁移或扩缩容时无需改代码 |
| 原始文本透传 | 直接返回 `String`，未封装 `ResultVO`，与正式接口风格不同 |
| 代码内保留三种方式编号 | 方式 1 注释保留，方式 2 生效，`//3.` 预留 Feign 等方式，便于按教程递进 |

## 5. 已知问题 / 风险

- **`choose()` 结果未判空**：Eureka 中无 `PRODUCT` 实例时 `choose` 返回 `null`，`serviceInstance.getHost()` 直接抛 `NullPointerException`，接口返回 500 且无友好提示。
- **服务名硬编码且大小写敏感**：`"PRODUCT"` 为字符串常量，若 `product` 服务未注册或注册名不一致将取不到实例；建议提取为常量并与 `spring.application.name` 对齐。
- **每次请求新建 RestTemplate**：无连接池复用，频繁调用会产生额外建连开销；且未配置连接/读取超时，目标服务卡住时调用线程会长时间阻塞。
- **无超时与异常处理**：`RestClientException` 未被捕获，product 实例不可用或返回错误时接口直接 500，无降级或重试。
- **返回值类型不一致**：正式接口返回 `ResultVO`，本接口返回裸 `String`，且 product 返回值含单引号 `this is product' msg`，调用方解析时容易混淆。
- **注释代码保留**：方式 1 的注释代码与生效代码变量名重复，如取消注释需先调整实现；`//3.` 占位尚无对应实现。
- **`@Autowired` 字段注入**：`LoadBalancerClient` 采用字段注入，不利于单元测试与构造器注入规范。

## 6. 建议改进方向

1. 对 `serviceInstance` 判空，取不到实例时记录错误日志并返回统一错误响应（如 `ResultVOUtil.error(...)` 或抛出业务异常）。
2. 将 `"PRODUCT"` 提取为常量（如 `ServiceNameConst.PRODUCT`），或与服务名大小写约定统一后使用 `"product"`。
3. 将 `RestTemplate` 注册为 Spring Bean（`@Bean` + `RestTemplateBuilder` 设置 connect/read timeout），并改用构造器注入 `LoadBalancerClient`。
4. 进一步改为 `@LoadBalanced RestTemplate`，调用地址直接写 `http://product/msg`，省去手动选实例与拼接 URL。
5. 补充第 3 种方式（OpenFeign `@FeignClient(name = "product")`），与 `//3.` 占位对应，并保留方式编号便于对照教程。
6. 若该接口长期保留，将其返回值封装为 `ResultVO<String>`，并增加统一异常处理（`@ControllerAdvice`）避免默认 500 响应。
