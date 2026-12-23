# Config Client 配置变更说明

> 分支：`peizhi_6.3`
> 对应课程：第 6 章 统一配置中心 · 6-3 Config Client

## 1. 变更概述

将 `order` 服务改造为 Spring Cloud Config Client：启动时通过 Eureka 发现 `config` 配置中心服务，按 `profile` 拉取远程 Git 仓库 `config-repo/` 下对应的配置文件（如 `order-dev.yml`、`order.yml`），从而把数据源、Eureka 等配置从本地迁移到配置中心集中管理。

同时新增 `EnvController`，通过 `/env/print` 接口返回配置中心下发的 `env` 属性，用于验证配置是否成功拉取及 `profile` 是否生效。

## 2. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `order/server/pom.xml` | 修改 | 新增 `spring-cloud-config-client`、`spring-cloud-starter-bootstrap` 依赖 |
| `order/server/src/main/resources/bootstrap.yml` | 新增 | 应用名、Config Client（Eureka 发现）配置、Eureka 地址 |
| `order/server/src/main/resources/application.yml` | 修改 | 精简为仅保留 `server.port: 8082` |
| `order/server/src/main/java/com/imooc/order/controller/EnvController.java` | 新增 | 读取并返回 `env` 属性的验证接口 |
| `order/docs/guide/configure-config-client.md` | 新增 | 本文档 |

## 3. pom.xml 依赖

在 `order/server/pom.xml` 中新增：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-config-client</artifactId>
</dependency>

<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-bootstrap</artifactId>
</dependency>
```

- `spring-cloud-config-client`：Config Client 核心依赖，启动时连接配置中心并加载远程配置；版本由 `spring-cloud-dependencies:2020.0.6` 统一管理（3.0.6）。
- `spring-cloud-starter-bootstrap`：开启 bootstrap 上下文。Spring Cloud 2020.0.x 起 bootstrap 默认关闭，缺少该依赖时 `bootstrap.yml` 不会被加载，数据源等配置缺失，启动会报 `Cannot determine embedded database driver class for database type NONE`。视频使用 Spring Boot 2.0，bootstrap 默认开启，因此视频中无需该依赖。

## 4. 配置文件

### 4.1 bootstrap.yml

文件：`order/server/src/main/resources/bootstrap.yml`

```yaml
spring:
  application:
    name: order
  cloud:
    config:
      fail-fast: true
      discovery:
        enabled: true
        service-id: config
      profile: dev
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
```

配置项说明：

| 配置项 | 值 | 作用 |
|---|---|---|
| `spring.application.name` | `order` | 应用名，同时作为向配置中心请求配置时的 `application` 名称 |
| `spring.cloud.config.fail-fast` | `true` | 拉取配置失败时立即启动失败并给出明确原因；默认 `false` 会静默忽略拉取失败，后续才报数据源缺失等难以定位的错误 |
| `spring.cloud.config.discovery.enabled` | `true` | 通过服务发现（Eureka）定位配置中心，而非写死 `uri` |
| `spring.cloud.config.discovery.service-id` | `config` | 配置中心在 Eureka 中注册的服务名，对应 `config` 模块的 `spring.application.name` |
| `spring.cloud.config.profile` | `dev` | 启用的配置环境，决定拉取 `order-dev.yml`（以及默认的 `order.yml`） |
| `eureka.client.service-url.defaultZone` | `http://localhost:8761/eureka/` | Eureka 注册中心地址，配置中心发现与自身注册都依赖它 |

要点：

- `bootstrap.yml` 在应用上下文启动的最早阶段加载，保证在创建数据源等 Bean 之前先拿到配置中心的配置。
- 将 `eureka` 配置也放在 `bootstrap.yml`，是因为 `spring.cloud.config.discovery.enabled=true` 时，客户端必须在引导阶段就注册/查询 Eureka。
- 视频中 `service-id` 写作 `CONFIG`，本项目配置中心注册名为 `config`，统一使用小写。

### 4.2 application.yml

文件：`order/server/src/main/resources/application.yml`

```yaml
server:
  port: 8082
```

- 数据源、Eureka、`spring.application.name` 等配置已由配置中心下发（见 `config-repo/order.yml` 与 `config-repo/order-dev.yml`），本地不再重复维护。
- `server.port` 保留在本地，因为 `config-repo/order*.yml` 中未包含端口配置；端口必须在 Web 容器启动前确定，且配置中心也不负责该字段。

## 5. EnvController

文件：`order/server/src/main/java/com/imooc/order/controller/EnvController.java`

```java
@RestController
@RequestMapping("/env")
public class EnvController {

    @Value("${env}")
    private String env;

    @GetMapping("/print")
    public String print() {
        return env;
    }

}
```

- `@Value("${env}")` 注入配置中心下发的 `env` 属性：`config-repo/order-dev.yml` 中为 `env: dev`，`order-test.yml` 中为 `env: test`。
- `GET /env/print` 将 `env` 值返回，用于直观判断当前生效的配置环境。

## 6. 验证方式

1. 启动 `eurkea` 注册中心（`8761`）。
2. 启动 `config` 配置中心（`8081`），确认 `http://localhost:8761` 中已注册 `CONFIG` 服务。
3. 在 `order` 模块启动 `OrderApplication`。
4. 访问验证接口：

```text
GET http://localhost:8082/env/print
```

- `bootstrap.yml` 中 `profile: dev` 时返回 `dev`；
- 将 `profile` 改为 `test` 后重启，返回 `test`。

## 7. 注意事项

- 启动顺序：先 `eurkea`，再 `config`，最后 `order`；配置中心未启动时客户端无法拉取配置，数据源等 Bean 创建会失败。
- Config Server 读取的是远程 Git 仓库（`master` 分支，`config-repo/` 目录）中的配置；修改 `config-repo/order-dev.yml` 后需提交并推送到远程仓库才会生效，且默认需重启 `order` 服务（配置动态刷新在后续 Spring Cloud Bus 章节实现）。
- 当前 `config-repo/` 仅包含 `order.yml`、`order-dev.yml`、`order-test.yml`；若后续把 `product` 也接入 Config Client，需要先补充 `config-repo/product.yml`。
- 公开仓库中的数据库账号密码为明文测试数据，生产环境应改为加密配置或环境变量。
