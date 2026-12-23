# Config Server 配置变更说明

> 分支：`peizhi6.2`
> 对应课程：第 6 章 统一配置中心 · 6-2 Config Server

## 1. 变更概述

新增 `config` 统一配置中心模块：作为 Eureka 客户端注册到注册中心，使用远程 Git 仓库作为配置存储后端，对外提供 Spring Cloud Config Server 的配置读取接口。

配置文件位于远程仓库 `https://github.com/whao159107/springcloud_sell.git` 的 `config-repo/` 子目录中（`master` 分支）。

## 2. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `config/pom.xml` | 新增 | Config Server、Eureka Client 依赖与构建配置 |
| `config/src/main/java/com/imooc/config/ConfigApplication.java` | 新增 | 启动类，开启配置中心与注册发现 |
| `config/src/main/resources/application.yml` | 新增 | 应用名、远程 Git 仓库、端口与 Eureka 地址 |
| `config/src/test/java/com/imooc/config/ConfigApplicationTests.java` | 新增 | 上下文加载测试 |
| `config/README.md` | 新增 | 模块说明、技术栈与运行方式 |
| `config/docs/guide/configure-config-server.md` | 新增 | 本文档 |
| `config/doc/ConfigServer_layered分析.md` | 新增 | Config Server 分层与流程分析文档 |
| `config-repo/README.md` | 新增 | 配置目录说明 |
| `config-repo/order.yml` | 新增 | `order` 服务默认配置 |
| `config-repo/order-test.yml` | 新增 | `order` 服务 `test` 环境配置 |
| `config-repo/order-dev.yml` | 新增 | `order` 服务 `dev` 环境配置 |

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
          uri: https://github.com/whao159107/springcloud_sell.git
          default-label: master
          search-paths: config-repo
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
| `spring.cloud.config.server.git.uri` | `https://github.com/whao159107/springcloud_sell.git` | 远程配置仓库地址（公开仓库，无需账号密码） |
| `spring.cloud.config.server.git.default-label` | `master` | 默认读取的分支 |
| `spring.cloud.config.server.git.search-paths` | `config-repo` | 配置仓库搜索路径：在仓库的 `config-repo/` 子目录中查找配置文件 |
| `eureka.client.service-url.defaultZone` | `http://localhost:8761/eureka/` | Eureka 注册中心地址 |
| `server.port` | `8081` | 服务端口，避免与 `product`（8080）、`order`（8082）冲突 |

说明：

- 视频中使用 Gitee 私有仓库并配置 `username`/`password`；该仓库与凭据现已失效。
- 本工程将配置文件提交到公开的 GitHub 仓库，因此不需要账号密码。
- `search-paths: config-repo` 是关键配置：Spring Cloud Config 默认只搜索仓库根目录，配置文件位于 `config-repo/` 子目录，必须显式指定搜索路径。

### 2.4 配置仓库

远程仓库：`https://github.com/whao159107/springcloud_sell.git`，配置文件位于 `config-repo/` 子目录（`master` 分支）：

| 文件 | 说明 |
|---|---|
| `config-repo/order.yml` | `order` 服务默认配置（对应 `default` profile） |
| `config-repo/order-test.yml` | `order` 服务 `test` 环境配置，末尾带 `env: test` |
| `config-repo/order-dev.yml` | `order` 服务 `dev` 环境配置，末尾带 `env: dev`、`label: release` |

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
- `order-dev.yml` 在以上内容基础上追加 `env: dev` 与 `label: release`。
- 文件名遵循 `{application}-{profile}.yml` 约定。

## 3. 验证方式

1. 启动 `eurkea` 注册中心（`8761`）。
2. 在 `config` 模块执行 `mvn spring-boot:run`（需要访问 GitHub 时按 3.1 配置代理）。
3. 访问以下接口：

```text
http://localhost:8081/order/default
http://localhost:8081/order-default.yml
http://localhost:8081/order/test
http://localhost:8081/order-test.yml
http://localhost:8081/order-dev.yml
http://localhost:8081/master/order-test.yml
```

说明：

- Config Server 的接口格式只有三种：`/{application}/{profile}`、`/{application}-{profile}.yml`、`/{label}/{application}-{profile}.yml`。
- `/order.yml` 不是合法路由，会返回 404；`order.yml` 是 `default` profile 的配置，应使用 `/order/default` 或 `/order-default.yml`。
- `/order/test` 为 `{name}/{profile}` 形式，等价于读取 `order-test.yml`。
- 返回体中的 `name` 为 `order`、`profiles` 为对应环境、`propertySources` 包含 Git 仓库地址与配置内容，即表示配置中心工作正常。

### 3.1 代理配置

JGit 不会读取 Windows 系统代理（IE 选项），只认 JVM 代理参数。能打开浏览器访问 GitHub 但 Config Server 报 `cannot open git-upload-pack` / `SocketTimeoutException` 时，需要在启动参数中显式指定代理（端口以本机实际代理为准）：

```text
-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=26423 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=26423
```

IDEA 中添加到 `ConfigApplication` 运行配置的 VM options；命令行运行 jar 时直接追加在 `-jar` 之前。

## 4. 注意事项

- Config Server 第一次访问时会克隆远程仓库到本地缓存（默认在系统临时目录），需保证能访问 GitHub；国内网络或代理环境按 3.1 配置 JVM 代理。
- 修改远程仓库中的配置后需提交并推送，配置中心才会读取到新内容（后续章节接入 Spring Cloud Bus 实现自动刷新）。
- 配置中心仅负责下发配置，服务端自身的 `spring.application.name`、注册中心地址等仍需保留在本地配置中。
- 公开仓库中的数据库账号密码为明文测试数据，生产环境应改为加密配置或环境变量。

## 5. 后续

- 6-3 Config Client：为 `order`、`product` 增加 `bootstrap.yml`，通过 `spring.cloud.config.discovery.service-id` 从配置中心拉取配置。
- 6-4 之后：接入 Spring Cloud Bus 与 WebHooks 实现配置动态刷新。
