# Spring Cloud Bus 配置动态刷新实操

> 分支：`peizhi_6.5`
> 对应课程：第 6 章 统一配置中心 · 6-5 Spring Cloud Bus 实操
> 视频：`6-5 Spring Cloud Bus实操 00_00_00-00_22_04.mp4`（时长 22:04）
> 说明：本文为视频实操内容整理与项目适配说明；`peizhi_6.5` 分支已按本文落地 config / order 的 Bus 接入（`config-repo/order-dev.yml` 中的 `girl` 配置需同步推送到远程 GitHub 仓库后才对 Config Server 生效）。

## 1. 概述

上一节（6-3 Config Client）接入配置中心后，修改远程 Git 仓库中的配置文件，`order` 服务必须重启才能读取到新值。本节引入 **Spring Cloud Bus**：以 RabbitMQ 作为消息总线，把配置变更事件广播给所有微服务实例，触发 `@RefreshScope` Bean 重新加载配置，实现**不重启服务的动态刷新**。

整体流程（对应视频 07:44 的原理图）：

```text
远端 Git（配置仓库） ──> config-server ──(POST /actuator/bus-refresh)──> RabbitMQ（消息总线）
                                                                              │
                                                                              ├──> order
                                                                              └──> product
```

| 角色 | 作用 |
|---|---|
| 远端 Git 仓库 | 存放各服务按环境拆分的配置文件（`config-repo/`） |
| 本地 Git 缓存 | Config Server 拉取远程仓库后的本地副本（`basedir`） |
| config-server | 读取配置，同时作为 Bus 的一个节点，提供刷新入口 |
| RabbitMQ | 消息总线载体，向所有订阅的微服务实例广播刷新事件 |
| config-client（order / product） | 订阅总线消息，收到 `RefreshRemoteApplicationEvent` 后刷新配置 |

## 2. 视频操作时间线

| 时间 | 操作 |
|---|---|
| 00:00–00:24 | 查看 RabbitMQ 管理台（`localhost:15672`，RabbitMQ 3.7.3 / Erlang 20.1.7），打开 IDEA 中的 `config` 工程 |
| 00:24–01:20 | `config/pom.xml`：parent 改为 `spring-boot-starter-parent:2.0.0.BUILD-SNAPSHOT`，`spring-cloud.version=Finchley.M2`，新增 `spring-cloud-starter-bus-amqp` |
| 01:20–03:20 | `config/application.yml` 配置 Git 仓库与 Eureka；启动 Config Server，注册到 Eureka，RabbitMQ 自动出现 `springCloudBus.anonymous.*` 队列 |
| 03:28–04:40 | `order` 工程引入 `spring-cloud-starter-bus-amqp`（误带版本 `1.1.0.RELEASE`），启动报 `NoClassDefFoundError: feign/FeignBuilder` 与 `ClassNotFoundException: com.imooc.product.client.ProductClient` |
| 04:40–05:56 | 去掉 bus-amqp 版本号（交由 `spring-cloud-dependencies` 管理），补齐 `gson`、`spring-cloud-starter-openfeign`、`product-client`、`order-common`；order 启动成功，RabbitMQ 出现 order 队列 |
| 06:00–07:36 | 在 Gitee 修改 `config-repo/order-test.yml` 的 `env`：config-server 的 `/envprint` 立即变化，order 的 `/envprint` 不变 |
| 07:44–07:52 | 讲解原理图（见第 1 节） |
| 08:00–09:12 | `config/application.yml` 增加 `management.endpoints.web.exposure.include: "*"`，重启后暴露 `/actuator/bus-refresh` |
| 09:16–10:40 | 用 Docker 启动 RabbitMQ；执行 `curl -v -X POST http://localhost:8080/actuator/bus-refresh`，返回 `HTTP/1.1 204` |
| 10:48–12:00 | order 收到刷新消息并重建 Spring 上下文，但 `/envprint` 仍不更新——`EnvController` 缺少 `@RefreshScope` |
| 12:04–12:48 | 给 `EnvController` 加上 `@RefreshScope` |
| 13:04–14:56 | 在 Gitee 将 `env` 依次改为 `test3`、`test4` 并提交 + bus-refresh，order 输出最新值；随后在 yml 中新增 `girl` 配置（`name: lili`、`age: 18`） |
| 15:04–16:32 | 新增 `GirlConfig`（`@ConfigurationProperties("girl")` + `@RefreshScope`）与 `GirlController`（`GET /girl/print`） |
| 16:40–19:04 | 重启 order，`/girl/print` 输出 `name:lili age:18`；Gitee 把 `age` 改为 19，bus-refresh 后变为 `age:19` |
| 19:44–21:36 | Gitee 配置 WebHooks 实现自动刷新：URL 填 `/actuator/bus-refresh`，因公网访问不到 localhost，用 NATAPP 内网穿透暴露 8080 端口 |
| 21:44–22:04 | 再次提交 `age` 修改，无需手动 curl，order 自动刷新为新值 |

## 3. 实操步骤（视频做法）

### 3.1 准备 RabbitMQ

视频开始时本机已运行 RabbitMQ（`localhost:15672`），中途演示了用 Docker 重建：

```bash
docker run -d --hostname my-rabbit \
  -p 5672:5672 -p 15672:15672 \
  rabbitmq:3.7.3-management
```

- `5672`：AMQP 通信端口，应用通过它收发消息；
- `15672`：管理台端口，可在 `Queues` 页看到 `springCloudBus.anonymous.*` 队列及消费者。

### 3.2 config 模块（Config Server）引入 Bus

`config/pom.xml` 新增：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-bus-amqp</artifactId>
</dependency>
```

版本由 `spring-cloud-dependencies` BOM 统一管理，**不要手写版本号**。

`config/application.yml` 新增 actuator 端点暴露配置（视频为 Spring Boot 2.0 写法）：

```yaml
management:
  endpoints:
    web:
      exposure:
        include: "*"
```

> 视频里 config-server 是作为刷新入口（请求落到它身上），所以 config-server 自身也必须引入 bus-amqp 并暴露 actuator 端点，否则 `/actuator/bus-refresh` 不存在（404）。

### 3.3 order 模块（Config Client）引入 Bus

`order` 的 `pom.xml` 新增同样的依赖：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-bus-amqp</artifactId>
</dependency>
```

视频中的坑：最初写了 `<version>1.1.0.RELEASE</version>`，与 Spring Cloud 版本不匹配，启动时报：

```text
NoClassDefFoundError: feign/FeignBuilder
ClassNotFoundException: com.imooc.product.client.ProductClient
```

删除版本号、由 BOM 管理后恢复正常。

### 3.4 需要刷新的 Bean 加 `@RefreshScope`

`EnvController`（视频中已存在）加上 `@RefreshScope`：

```java
@RestController
@RequestMapping("/env")
@RefreshScope
public class EnvController {

    @Value("${env}")
    private String env;

    @GetMapping("/print")
    public String print() {
        return env;
    }

}
```

`@Value` 注入的字段只有所在 Bean 是 `@RefreshScope` 时才会在刷新后重新注入；不加时 `/envprint` 始终是启动时的旧值。

### 3.5 配置属性绑定类 GirlConfig 与验证接口 GirlController

`order/config/GirlConfig.java`：

```java
@Data
@Component
@ConfigurationProperties("girl")
@RefreshScope
public class GirlConfig {

    private String name;

    private Integer age;

}
```

`order/controller/GirlController.java`：

```java
@RestController
public class GirlController {

    @Autowired
    private GirlConfig girlConfig;

    @GetMapping("/girl/print")
    public String print() {
        return "name:" + girlConfig.getName() + " age:" + girlConfig.getAge();
    }

}
```

- `@ConfigurationProperties("girl")` 绑定配置文件中的 `girl.*`；
- `@RefreshScope` 保证刷新后重新创建实例并绑定新值（两个注解都要有）；
- 依赖 Lombok 的 `@Data` 生成 getter/setter。

### 3.6 修改配置仓库

在 Gitee 的 `config-repo/order-test.yml` 中追加（视频）：

```yaml
girl:
  name: lili
  age: 18
```

修改后提交到远程仓库，后续把 `age` 改为 `19` 再提交用于验证刷新。

## 4. 验证步骤

1. 启动顺序：`eurkea`（8761）→ `config` → `order`（视频中 config 为 8080、order 为 8081）。
2. 打开 RabbitMQ 管理台 `http://localhost:15672`，`Queues` 中应出现 `springCloudBus.anonymous.*` 队列，且消费者数量 ≥ 1（config 与 order 各有一个匿名队列）。
3. 修改 `order-test.yml` 并推送到远程仓库。
4. 手动触发刷新：

```bash
curl -v -X POST http://localhost:8080/actuator/bus-refresh
# 返回 HTTP/1.1 204
```

5. 访问验证接口：

```text
GET http://localhost:8081/envprint   → 返回最新 env 值
GET http://localhost:8081/girl/print → name:lili age:19
```

视频中可观察到：执行 bus-refresh 后 order 日志出现上下文 refresh 日志（`Received remote refresh request. Keys refreshed [...]`），说明消息到达并被处理。

## 5. WebHooks 自动刷新（可选）

手动 curl 只是验证手段，实际希望 Git 一 push 就自动刷新：

1. 在 Gitee 仓库「管理 → WebHooks」新增 WebHook：
   - URL：`http://<公网可达地址>/actuator/bus-refresh`
   - 请求方式：POST
   - 触发事件：Push
2. 本地 `localhost:8080` 公网不可达，视频使用 NATAPP 内网穿透：
   - 注册后在本地运行 natapp 客户端，得到形如 `http://5a3818.natappfree.cc -> 127.0.0.1:8080` 的隧道；
   - WebHook URL 填 `http://5a3818.natappfree.cc/actuator/bus-refresh`。
3. 之后每次 push，Gitee 自动 POST 到刷新端点，所有客户端自动更新配置。

## 6. 设计要点总结

| 要点 | 说明 |
|---|---|
| RabbitMQ 是 Bus 的传输载体 | 需提前启动；各节点建立匿名队列 `springCloudBus.anonymous.*` 订阅总线 |
| config-server 也要接入 Bus | 刷新请求发到 config-server 的 `/actuator/bus-refresh`，由它把事件广播到总线；config-server 自身不引入 bus-amqp 就没有该端点 |
| 所有需要刷新的客户端都要引 bus-amqp | 如 order、product；未接入的节点收不到广播 |
| actuator 端点需显式暴露 | Boot 2.x 默认只暴露 `health`、`info`，需 `management.endpoints.web.exposure.include` 放开刷新端点 |
| 刷新入口 POST 返回 204 | 只表示事件已发布到总线，客户端处理是异步的，稍等再看结果 |
| `@RefreshScope` 是刷新生效的关键 | 普通 Bean（`@Value`）和 `@ConfigurationProperties` Bean 都要加，否则值不会变化，但上下文仍会重建 |
| `@ConfigurationProperties` 与 `@RefreshScope` 搭配 | 属性绑定类既要声明前缀绑定，又要 `@RefreshScope` 才能在刷新后重建 |
| 局部刷新 | 视频通过给单个 Bean 加 `@RefreshScope` 实现"该刷新的刷新、不该动的不动"；配合目标参数可只刷新指定实例（新版为 `/actuator/busrefresh/{destination}`） |

## 7. 已知问题 / 踩坑记录

- **手写 bus-amqp 版本号导致依赖冲突**：视频中写 `1.1.0.RELEASE` 后出现 `NoClassDefFoundError: feign/FeignBuilder` 和 `ClassNotFoundException: ProductClient`；去掉版本号交由 `spring-cloud-dependencies` 管理即可。
- **端点未暴露导致 404**：config-server 未配置 `management.endpoints.web.exposure.include` 时访问 `/actuator/bus-refresh` 不可用。
- **未加 `@RefreshScope` 不生效**：order 已收到刷新事件、日志显示上下文重建，但 `/envprint` 仍返回旧值，原因是 `EnvController` 没有 `@RefreshScope`。
- **WebHook 指向 localhost 不可达**：Gitee 服务器无法访问本机 8080，必须使用内网穿透（视频用 NATAPP）或公网部署。
- **配置未推送到远程不生效**：Config Server 读取的是远程 Git 仓库（及本地缓存），只在本地改文件不会触发刷新。
- **视频中的凭据/内网穿透地址均已失效**：视频用的是私有 Gitee 仓库账号密码和临时 natapp 隧道，不可照抄。

## 8. 与本项目的适配差异

视频使用 Spring Boot 2.0 / Spring Cloud Finchley，本项目配置中心与 order 的版本和端口不同，落地时需按项目实际调整：

| 项目 | 视频 | 本项目 |
|---|---|---|
| config 模块 | Spring Boot 2.0.0.BUILD-SNAPSHOT，Spring Cloud Finchley.M2 | Spring Boot 2.5.3，Spring Cloud 2020.0.6 |
| order 模块 | Spring Boot 2.0，单模块 | Spring Boot 2.4.2，多模块（`order/server` 为实际启动模块） |
| 配置仓库 | Gitee 私有仓库（账号密码写在 yml） | GitHub 公开仓库 `whao159107/springcloud_sell`，`config-repo/` 子目录 |
| config 端口 | 8080 | 8081 |
| order 端口 | 8081 | 8082 |
| order profile | `test`（order-test.yml） | `dev`（order-dev.yml） |
| 刷新端点 | `/actuator/bus-refresh` | Spring Cloud 2020.0.x 起改名为 **`/actuator/busrefresh`**（`bus-refresh` 会 405/404），端点暴露写 `busrefresh` 或 `*` |
| Eureka 服务名 | `CONFIG` | `config`（`discovery.service-id: config`） |
| 属性绑定类 | 视频现场新建 `GirlConfig` | 需放在 `order/server` 内（如 `com.imooc.order.config`），并确保 `@EnableConfigurationProperties` 或 `@ConfigurationPropertiesScan` 生效 |

### 8.1 本项目落地清单（已实施）

1. `config/pom.xml` 增加 `spring-cloud-starter-bus-amqp`、`spring-boot-starter-actuator` 依赖。
2. `config/src/main/resources/application.yml` 增加 `management.endpoints.web.exposure.include: busrefresh`（或 `*`）。
3. `order/server/pom.xml` 增加 `spring-cloud-starter-bus-amqp`、`spring-boot-starter-actuator` 依赖（版本由 BOM 管理，不手写）。
4. `order/server` 的 `EnvController` 增加 `@RefreshScope`（`org.springframework.cloud.context.config.annotation.RefreshScope`）。
5. `order/server` 新增 `GirlConfig`（`@ConfigurationProperties("girl")` + `@RefreshScope`）与 `GirlController`（`GET /girl/print`）。
6. 在 `config-repo/order-dev.yml`（或 `order.yml`）中补充 `girl.name`、`girl.age` 等用于演示的配置，并推送到远程仓库。
7. 启动顺序：`eurkea`（8761）→ RabbitMQ（本机需已安装并启动，或 Docker 启动）→ `config`（8081）→ `order`（8082）。
8. 验证命令（端点已改名）：

```bash
curl -v -X POST http://localhost:8081/actuator/busrefresh
curl http://localhost:8082/env/print
curl http://localhost:8082/girl/print
```

9. 可选：配置 GitHub/Gitee WebHook 指向内网穿透地址，实现 push 自动刷新（需公网入口，本地无法直接演示）。

## 9. 参考

- [Config Server 配置说明](configure-config-server.md)
- [Config Client 配置变更说明](../../../order/docs/guide/configure-config-client.md)
- Spring Cloud Bus 官方文档（2020.0.x）：<https://docs.spring.io/spring-cloud-bus/docs/3.0.6/reference/html/>
