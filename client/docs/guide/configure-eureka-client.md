# Eureka 客户端配置变更说明

> 分支：`learn_3.3`

## 1. 变更概述

为 `client` 模块补充 Eureka 客户端配置与项目说明，使其能够作为微服务注册到 `http://localhost:8761/eureka/` 的 Eureka 注册中心，并配置应用名称以正常显示服务名。

## 2. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `src/main/resources/application.yml` | 新增/修改 | Eureka 客户端注册中心地址配置、应用名称配置 |
| `README.md` | 新增 | 项目说明、技术栈与运行方式 |

### 2.1 application.yml

```yaml
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
  instance:
    lease-renewal-interval-in-seconds: 5
    lease-expiration-duration-in-seconds: 15
spring:
  application:
    name: client
```

配置项说明：

| 配置项 | 值 | 作用 |
|---|---|---|
| `eureka.client.service-url.defaultZone` | `http://localhost:8761/eureka/` | 指定 Eureka 注册中心地址，客户端启动后向该地址注册 |
| `eureka.instance.lease-renewal-interval-in-seconds` | `5` | 心跳续约间隔（秒），默认 30；本地开发缩短以便快速感知实例状态 |
| `eureka.instance.lease-expiration-duration-in-seconds` | `15` | 租约过期时间（秒），默认 90；本地开发缩短以便实例停止后快速过期 |
| `spring.application.name` | `client` | 应用名称，作为注册到 Eureka 的服务名，控制台显示为 `client` 而非 `UNKNOWN` |

### 2.2 README.md

包含模块简介、技术栈、项目结构、构建与运行方式及配置说明，与 `eurkea/README.md` 风格保持一致。

## 3. 使用方式

```bash
# 1. 先启动 eurkea 模块（注册中心，8761 端口）
cd eurkea
# 在 IDEA 中运行 EurkeaApplication

# 2. 再启动 client 模块（默认 8080 端口）
cd client
# 在 IDEA 中运行 ClientApplication
```

验证：

- 浏览器访问 `http://localhost:8761`，控制台 Applications 列表中应出现名为 `client` 的实例（`UP`），不再是 `UNKNOWN`。
- 客户端启动日志中不再出现连接 `8761` 失败的异常。

## 4. 说明与后续建议

- `client/pom.xml` 已引入 `spring-cloud-starter-netflix-eureka-client`；Spring Cloud 2020.0.x 中该类路径存在即自动注册，无需在启动类添加 `@EnableEurekaClient`。
- 已通过 `spring.application.name: client` 指定服务名，注册后 Eureka 控制台显示为 `client`。
- 已缩短心跳间隔（5 秒）和租约过期时间（15 秒），配合服务端 `eviction-interval-timer-in-ms: 5000` 便于本地开发快速清理下线实例；生产环境建议使用默认值。
- 当前未配置 `server.port`，客户端默认监听 `8080`；同一台机器启动多个客户端模块时需分别指定端口。
- 本地开发时若客户端停止或心跳不足，Eureka 控制台会出现 `EMERGENCY! EUREKA MAY BE INCORRECTLY CLAIMING INSTANCES ARE UP...` 自我保护告警，已停止的实例仍会短暂显示 `UP`；这是服务端保护机制，重新启动客户端约 1 分钟后恢复。开发环境可在服务端配置 `eureka.server.enable-self-preservation: false` 关闭（生产环境不建议）。
- `client/pom.xml` 中 `spring-boot-maven-plugin` 配置了 `<skip>true</skip>`，会导致命令行 `mvn spring-boot:run` 被跳过；可在 IDEA 中直接运行 `ClientApplication`，或移除该配置（临时覆盖可加 `-Dspring-boot.run.skip=false`）。
- `client/.codegraph/` 为 codegraph 生成的索引目录，不纳入提交。
