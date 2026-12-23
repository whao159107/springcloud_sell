# Config Server 配置变更说明

> 分支：`peizhi6.2`
> 对应课程：第 6 章 统一配置中心 · 6-2 Config Server

## 1. 变更概述

新增 `config` 统一配置中心模块：作为 Eureka 客户端注册到注册中心，使用 Git 仓库作为配置存储后端，对外提供 Spring Cloud Config Server 的配置读取接口。

配置仓库地址、账号密码按视频原样配置为远程 Gitee Git 仓库。

## 2. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `config/pom.xml` | 新增 | Config Server、Eureka Client 依赖与构建配置 |
| `config/src/main/java/com/imooc/config/ConfigApplication.java` | 新增 | 启动类，开启配置中心与注册发现 |
| `config/src/main/resources/application.yml` | 新增 | 应用名、Git 仓库、端口与 Eureka 地址 |
| `config/src/test/java/com/imooc/config/ConfigApplicationTests.java` | 新增 | 上下文加载测试 |
| `config/README.md` | 新增 | 模块说明、技术栈与运行方式 |
| `config-repo/README.md` | 新增 | 配置仓库说明 |
| `config-repo/order-test.yml` | 新增 | `order` 服务 `test` 环境配置 |

### 2.1 启动类

```java
@SpringBootApplication
@EnableDiscoveryClient
@EnableConfigServer
public class ConfigApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConfigApplication.class, args);
    }

}
```

- `@EnableConfigServer`：开启 Config Server 自动配置，暴露 `/{application}/{profile}`、`/{application}-{profile}.yml` 等配置读取接口；缺少该注解时只是普通 Spring Boot 应用。
- `@EnableDiscoveryClient`：将配置中心注册到 Eureka，供配置客户端通过服务名发现。

### 2.2 pom.xml 依赖

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-config-server</artifactId>
</dependency>

<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-netflix-eureka-client</artifactId>
</dependency>

<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-test</artifactId>
    <scope>test</scope>
</dependency>
```

- 版本由 `spring-cloud-dependencies:2020.0.6` 统一管理，父工程为 `spring-boot-starter-parent:2.5.3`。
- 项目其他模块使用 Spring Boot 2.4.2，但 `spring-cloud-config-server:3.0.7` 与 2.4.2 存在 API 不兼容（启动后访问配置接口报 `NoSuchMethodError: ConfigDataLocation.split()`），因此 `config` 模块单独使用 2.5.3，与 Spring Cloud 2020.0.6 兼容。
- `spring-cloud-config-server` 内含 Spring Web 与 JGit，无需额外引入 `spring-boot-starter-web`。

### 2.3 application.yml

```yaml
spring:
  application:
    name: config
  cloud:
    config:
      server:
        git:
          uri: https://gitee.com/SpringCloud_Sell/config-repo
          username: liy835@163.com
          password: T#27h*E$cg@%}j
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
server:
  port: 8081
```

| 配置项 | 值 | 作用 |
|---|---|---|
| `spring.application.name` | `config` | 应用名，服务注册与配置发现使用的服务 ID |
| `spring.cloud.config.server.git.uri` | `https://gitee.com/SpringCloud_Sell/config-repo` | 配置仓库地址（与视频一致） |
| `spring.cloud.config.server.git.username` | `liy835@163.com` | 访问 Gitee 仓库的账号（视频中的值） |
| `spring.cloud.config.server.git.password` | `T#27h*E$cg@%}j` | 访问 Gitee 仓库的密码（视频中的值） |
| `eureka.client.service-url.defaultZone` | `http://localhost:8761/eureka/` | Eureka 注册中心地址 |
| `server.port` | `8081` | 服务端口，避免与 `product`（8080）、`order`（8082）冲突 |

说明：`git` 配置采用远程 Git 形式（与视频一致）；视频中的 Gitee 仓库凭据现已失效，实际拉取会返回认证失败/403，需要替换为可访问的远程仓库地址与账号密码。

### 2.4 配置仓库

配置仓库为远程 Git 仓库 `https://gitee.com/SpringCloud_Sell/config-repo`，文件命名遵循 `{application}-{profile}.yml` 约定，与视频中的仓库结构一致：

| 分支 | 文件 | 说明 |
|---|---|---|
| `master` | `order.yml` | `order` 服务默认配置（视频中 URL：`/order.yml`） |
| `master` | `order-test.yml` | `order` 服务 `test` 环境配置，末尾带 `env: test` |
| `release` | `order-dev.yml` | `order` 服务 `dev` 环境配置，末尾带 `env: dev`、`label: release`（视频中 URL：`/release/order-dev.yml`） |

`order.yml` / `order-test.yml` 内容示例：

```yaml
spring:
  application:
    name: order
  datasource:
    driver-class-name: com.mysql.cj.jdbc.Driver
    username: root
    password: 123456
    url: jdbc:mysql://127.0.0.1:3306/SpringCloud_Sell?characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
```

- `order-test.yml` 在以上内容基础上追加 `env: test`。
- `release` 分支的 `order-dev.yml` 追加 `env: dev` 与 `label: release`，用于演示 `/{label}/{name}-{profile}.yml` 形式按分支读取配置。
- 配置采用视频中的 Gitee 远程仓库形式；该仓库凭据现已失效。

## 3. 验证方式

1. 启动 `eurkea` 注册中心（`8761`）。
2. 在 `config` 模块执行 `mvn spring-boot:run`。
3. 访问以下接口，均返回 `order-test.yml` 内容：

```text
http://localhost:8081/order.yml
http://localhost:8081/order-test.yml
http://localhost:8081/order/test
http://localhost:8081/master/order-test.yml
http://localhost:8081/release/order-dev.yml
```

说明：

- `/order.yml`、`/order-test.yml` 读取 `master` 分支上的同名文件，分别返回默认配置与 `env: test` 的测试环境配置。
- `/order/test` 为 `{name}/{profile}` 形式，等价于读取 `order-test.yml`。
- `/release/order-dev.yml` 为 `{label}/{name}-{profile}.yml` 形式，读取 `release` 分支的 `order-dev.yml`（含 `env: dev`、`label: release`），验证按分支（label）读取配置的能力。

返回体中的 `name` 为 `order`、`profiles` 为对应环境、`label` 为分支名、`propertySources` 包含 Git 仓库地址与配置内容，即表示配置中心工作正常。

## 4. 注意事项

- 当前按视频配置指向 Gitee 远程仓库，若网络/凭据不可用需替换为可访问的远程 Git 仓库。
- 修改 `config-repo` 中的配置后需提交到 Git 仓库，配置中心才会读取到新内容（后续章节接入 Spring Cloud Bus 实现自动刷新）。
- 配置中心仅负责下发配置，服务端自身的 `spring.application.name`、注册中心地址等仍需保留在本地配置中。

## 5. 后续

- 6-3 Config Client：为 `order`、`product` 增加 `bootstrap.yml`，通过 `spring.cloud.config.discovery.service-id` 从配置中心拉取配置。
- 6-4 之后：接入 Spring Cloud Bus 与 WebHooks 实现配置动态刷新。
