# Config Server 统一配置中心分析

> 所属模块：`config`（`com.imooc.config.ConfigApplication`）
> 功能：作为 Eureka 客户端注册到注册中心，以 Git 仓库作为配置后端，对外提供 Spring Cloud Config Server 的配置读取接口
> 对应视频：第 6 章 统一配置中心 · 6-2 Config Server
> 相关文档：[Config Server 配置说明](../docs/guide/configure-config-server.md)

---

## 1. 概述

- 函数定位：`HTTP GET /{application}/{profile}` 等请求 → Config Server 框架 `EnvironmentController` → `MultipleJGitEnvironmentRepository` → JGit 读取 `config-repo` → 返回 `Environment`（`propertySources`）。
- 启动入口：`ConfigApplication.main(#13-15)`，类上三个注解共同完成「Spring Boot 应用 + Eureka 客户端 + 配置中心服务端」。
- 核心区别：与类似方案的对比表

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| 本地 `application.yml` | 每个服务各自维护配置，随 jar 打包 | 零依赖、启动即用 | 配置分散；修改需重新打包发布；无法按环境集中管理 |
| 仅 Eureka 注册中心 | 只做服务发现，配置仍在各服务本地 | 架构简单 | 不解决配置集中化问题 |
| 视频方案：Config Server + Gitee 远程仓库 | Gitee 私有仓库存放 `order*.yml`，配置中心用 `username`/`password` 拉取 | 配置集中、支持 `label`（分支）与多环境；可配合后续 Bus 动态刷新 | 依赖外网与仓库凭据；视频仓库已不可访问（403） |
| 本项目方案：Config Server + Gitee 远程仓库（与视频一致） | `uri: https://gitee.com/SpringCloud_Sell/config-repo` + `username`/`password` | 与视频配置完全一致；配置集中、支持 `label`（分支）与多环境 | 视频仓库凭据已失效（认证失败/403），当前环境无法实际拉取；需改用可用仓库或本地仓库 |

- 调用链：`ConfigApplication.main(#13-15)` → `@EnableConfigServer` 导入 Config Server 自动配置 → `ConfigServerAutoConfiguration` 注册 `EnvironmentController` / `ResourceController` → `EnvironmentRepository.findOne(name, profiles, label)` → `MultipleJGitEnvironmentRepository` → JGit 克隆/读取 `config-repo` 对应分支文件 → 返回 `Environment` JSON 或 `.yml`/`.properties` 文本。
- 命令示例：

```bash
# 默认配置（master: order.yml）
curl http://localhost:8081/order.yml

# 测试环境配置（master: order-test.yml）
curl http://localhost:8081/order-test.yml
curl http://localhost:8081/order/test

# 按分支读取（release: order-dev.yml）
curl http://localhost:8081/release/order-dev.yml
```

- 限制条件：
  - 需先启动 Eureka Server（`eurkea`，端口 `8761`）；否则 Config Server 可启动并对外提供接口，但无法完成服务注册；
  - `config-repo` 必须是合法 Git 仓库，且配置文件已 `git commit`；直接改工作区文件 Config Server 读取不到（JGit 读的是仓库提交内容/缓存）；
  - `spring.cloud.config.server.git.uri` 与视频一致，使用 Gitee 仓库 `https://gitee.com/SpringCloud_Sell/config-repo`；该仓库凭据现已失效（认证失败），联网拉取会失败，需替换为可访问的远程仓库；
  - 端口为 `8081`（视频为默认 `8080`；本工程 `product` 已占用 `8080`）；
  - 视频中的 Spring Boot `2.0.0.M3` / Spring Cloud `Finchley.M2` 已替换为本工程的 `2.5.3` / `2020.0.6`（兼容性原因见 `configure-config-server.md`）；
  - 本模块只负责下发配置，尚未引入 Config Client（6-3）与 Spring Cloud Bus（6-4 之后），配置变更不会自动推送到服务端。

## 2. 主流程图

### 2.1 ConfigApplication 启动主流程

![ConfigApplication 启动主流程](pic/ConfigApplication_main.svg)

### 2.2 Config Server 分层调用架构

![Config Server 分层调用架构](pic/ConfigServer_layered.svg)

图中实线表示请求/调用链，虚线表示配置读取、服务注册与框架开启关系。

## 3. 主要函数分析

> 说明：`config` 模块为 Spring Cloud Config Server 的标准装配，业务代码只有启动类 `ConfigApplication`；请求处理、Git 访问由框架自动配置提供。以下按「启动入口 → 注解（框架装配）→ 配置文件 → 配置仓库 → pom 依赖」展开。

### 主要函数清单

| 函数名 / 配置项 | 是否主要 | 处理方式 | 展开/汇总理由 |
|---|---|---|---|
| `ConfigApplication.main()` | 是 | 展开分析 | 应用启动入口，触发注解装配与容器启动 |
| `@SpringBootApplication` | 是 | 展开分析（框架说明） | 组件扫描 + 自动配置 |
| `@EnableDiscoveryClient` | 是 | 展开分析（框架说明） | 启用 Eureka 客户端注册与发现 |
| `@EnableConfigServer` | 是 | 展开分析（框架说明） | 导入 Config Server 配置，暴露 HTTP 接口 |
| `application.yml` 配置加载 | 是 | 展开分析 | 应用名、Git 仓库、Eureka、端口 |
| `EnvironmentRepository.findOne()`（框架） | 是 | 展开分析（框架说明） | 按 name/profile/label 读取 Git 仓库配置 |
| `ConfigApplicationTests.contextLoads()` | 否 | 汇总表格 | 上下文加载冒烟测试 |
| `spring-boot-maven-plugin` | 否 | 汇总表格 | 构建插件配置 |

### 3.1 ConfigApplication.main（13-15）

文件：`config/src/main/java/com/imooc/config/ConfigApplication.java:1-17`

```java
package com.imooc.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.config.server.EnableConfigServer;

@SpringBootApplication
@EnableDiscoveryClient
@EnableConfigServer
public class ConfigApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConfigApplication.class, args);
    }
}
```

**要点**：

- **唯一业务入口**：`main` 只做 `SpringApplication.run`，所有能力通过类上的注解和 `application.yml` 装配，符合 Config Server 的标准写法。
- **包路径约定**：包名 `com.imooc.config` 位于启动类所在包及子包下，`@SpringBootApplication` 默认扫描该包。
- **端口**：未在代码中指定，由 `application.yml` 的 `server.port: 8081` 决定。

### 3.2 启动类注解（8-10）

```java
@SpringBootApplication
@EnableDiscoveryClient
@EnableConfigServer
public class ConfigApplication {
```

**要点**：

- **`@SpringBootApplication`**：组合注解，开启配置类扫描与自动配置（含 Spring MVC、JGit 等依赖带来的自动配置）。
- **`@EnableDiscoveryClient`**：启用服务发现客户端；配合 `spring-cloud-starter-netflix-eureka-client` 与 `eureka.client.service-url.defaultZone`，启动后以应用名 `config` 注册到 Eureka，供 Config Client 通过服务名发现。
- **`@EnableConfigServer`**：Config Server 的核心开关，导入 `ConfigServerAutoConfiguration` 等配置，注册 `EnvironmentController`、`ResourceController` 及 `EnvironmentRepository`；缺少该注解时只是带 Git 依赖的普通 Spring Boot 应用，不会暴露配置接口。
- **注解顺序无影响**：三个注解均为声明式元数据，执行顺序由 Spring 容器统一处理。

#### 流程图

![Config Server 启动与请求处理流程](pic/ConfigApplication_main.svg)

### 3.3 application.yml 配置加载（1-15）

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

**要点**：

- **`spring.application.name: config`**：服务名，即 Eureka 中注册的 `CONFIG` 实例。
- **`spring.cloud.config.server.git.uri`**：与视频一致的 Gitee 仓库 `https://gitee.com/SpringCloud_Sell/config-repo`。
- **`username` / `password`**：视频中的 Gitee 账号与密码，用于访问仓库；该凭据现已失效，实际拉取会报认证失败。
- **未配置 `default-label`**：与视频一致，未指定 label 时默认读取 `master` 分支。
- **`eureka.client.service-url.defaultZone`**：Eureka 注册中心地址 `http://localhost:8761/eureka/`，与 `eurkea` 模块保持一致。
- **`server.port: 8081`**：规避 `product`（8080）与 `order`（8082）端口占用；视频中未显式配置端口，使用默认 `8080`。
- **无 `bootstrap.yml`**：配置中心自身的仓库位置与 Eureka 地址必须保留在本地配置中，否则无法启动拉取自身配置。

### 3.4 Config Server 请求处理（框架，`EnvironmentRepository.findOne`）

请求进入后由框架完成以下步骤：

1. `EnvironmentController` 解析路由：
   - `/{application}/{profile}`（如 `/order/test`）
   - `/{application}-{profile}.yml`（如 `/order-test.yml`）
   - `/{label}/{application}-{profile}.yml`（如 `/release/order-dev.yml`）
   - `/{label}/{application}-{profile}.properties`
2. 调用 `EnvironmentRepository.findOne(String name, String profiles, String label)`；
3. `MultipleJGitEnvironmentRepository`（继承 `JGitEnvironmentRepository`）定位 `uri` 指向的 Git 仓库，按 `label`（分支，缺省 `master`）检出对应内容；
4. 按 `{application}.yml` 与 `{application}-{profile}.yml` 查找并解析 YAML，合并为 `Environment` 的 `propertySources`；
5. URL 带 `.yml`/`.properties` 后缀时直接输出对应格式文本，否则返回包含 `name`、`profiles`、`label`、`propertySources` 的 JSON。

**要点**：

- **profile 与文件名对应**：`/order/test` 等价于查找 `order-test.yml`；`order.yml` 作为基础配置始终参与合并。
- **label 即分支**：`/release/order-dev.yml` 指定读取 `release` 分支的 `order-dev.yml`。
- **文件缺失报错**：请求的 name/profile 在仓库中不存在文件时，直接访问 `.yml` 返回 500（`Failed to load property source`），与视频中未创建 `order.yml` 时的报错一致。
- **仓库需提交**：JGit 读取的是 Git 提交内容，修改文件后必须先 `git commit`（必要时清理本地缓存目录）才能读到新配置。

### 3.5 config-repo 配置文件与视频对应关系

| 分支 | 文件 | 关键内容 | 验证 URL |
|---|---|---|---|
| `master` | `order.yml` | `spring.application.name=order`、datasource、eureka | `GET /order.yml` |
| `master` | `order-test.yml` | 同上 + `env: test` | `GET /order-test.yml`、`GET /order/test` |
| `release` | `order-dev.yml` | 同上 + `env: dev`、`label: release` | `GET /release/order-dev.yml` |

**要点**：

- **命名约定**：`{application}-{profile}.yml`，与视频中 Gitee 仓库的文件命名完全一致。
- **视频来源**：`order.yml`、`order-test.yml`、`release` 分支 `order-dev.yml` 均按视频 6-2 的操作还原。
- **驱动差异**：视频使用 `com.mysql.jdbc.Driver` 且不带时区参数；本项目与 `order` 模块保持一致，使用 `com.mysql.cj.jdbc.Driver` + `serverTimezone=Asia/Shanghai`，避免 MySQL 8 连接与驱动问题。

### 3.6 pom.xml 依赖与版本（6-53）

```xml
<parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>2.5.3</version>
</parent>
...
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

**要点**：

- **`spring-cloud-config-server`**：提供 Config Server 自动配置与 HTTP 接口，内含 Spring Web 与 JGit，无需额外引入 `spring-boot-starter-web`。
- **`spring-cloud-starter-netflix-eureka-client`**：Eureka 客户端，使 `@EnableDiscoveryClient` 生效。
- **版本选择**：`spring-cloud-dependencies:2020.0.6` 由 `dependencyManagement` 导入；父 POM 单独使用 `2.5.3`（其他模块为 `2.4.2`），因 `spring-cloud-config-server:3.0.7` 与 Boot 2.4.2 存在 `ConfigDataLocation.split()` 不兼容问题。

### 3.7 辅助项汇总

| 函数 / 配置 | 位置 | 说明 |
|---|---|---|
| `ConfigApplicationTests.contextLoads()` | `config/src/test/java/com/imooc/config/ConfigApplicationTests.java` | `@SpringBootTest` 上下文加载冒烟测试，不启动真实 Eureka 时需注意注册日志 |
| `spring-boot-maven-plugin` | `config/pom.xml:55-65` | 指定 `mainClass=com.imooc.config.ConfigApplication`，用于打包可执行 jar |

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 一个注解开启配置中心 | `@EnableConfigServer` 导入自动配置，暴露全套 Config Server 端点 |
| 配置与服务注册分离 | 配置中心自身使用本地 `application.yml`，其余服务配置集中存放在 `config-repo` |
| 按分支 + 环境拆分配置 | `master` 存默认/`test` 配置，`release` 分支存 `dev` 配置；URL 的 `label` 对应分支 |
| 与视频配置一致 | Gitee 远程仓库地址、账号密码按视频原样配置 |
| 独立父版本 | `config` 使用 Boot `2.5.3` + Cloud `2020.0.6`，规避与其他模块 `2.4.2` 的不兼容 |
| 端口错开 | `config:8081`、`product:8080`、`order:8082`、`eurkea:8761` 互不冲突 |
| 预留服务发现 | `@EnableDiscoveryClient` 为 6-3 Config Client 通过 `discovery.service-id=config` 发现配置中心做准备 |

## 5. 已知问题 / 风险

- **Gitee 仓库凭据失效**：视频中的仓库/账号密码当前认证失败（Incorrect username or password / 403），按视频配置启动后无法拉取任何配置。
- **配置需提交 Git**：直接编辑 `config-repo` 工作区文件不会生效，必须 `git commit`；视频中提供的 `basedir` 调试方式未采用。
- **明文敏感信息**：`order*.yml` 中的数据库账号密码（`root/123456`）明文存放在仓库中，任何能访问配置中心的人均可读取。
- **缺少 Config Client 与 Bus**：当前仅能通过 HTTP 查询配置，`order`/`product` 尚未接入，配置变更无法自动刷新。
- **端口与视频不同**：视频使用默认 `8080`，本项目为避让 `product` 改为 `8081`，按视频 URL 访问需替换端口。
- **版本与视频不同**：视频为 `2.0.0.M3` / `Finchley.M2`，本项目使用新版本，部分旧教程配置项（如旧版 `management.security.enabled`）不适用。
- **分支文件隔离**：`order-dev.yml` 只存在于 `release` 分支，在默认 `master` 上访问 `/order-dev.yml` 会失败（与视频一致，属预期行为）。
- **无鉴权**：Config Server 接口未开启认证，局域网内可直接读取所有配置。

## 6. 建议改进方向

- 将 `git.uri`/账号密码改为可配置项（环境变量或独立 profile），便于更换可访问的远程 Git 仓库。
- 为 Config Server 增加 Spring Security Basic 认证，并与后续 Config Client 的 `username`/`password` 配套。
- 将数据库密码等敏感配置改为占位符（`{cipher}` 加密或环境变量），避免明文入库。
- 统一各模块的 Spring Boot / Spring Cloud 版本，减少 `config` 单独使用 `2.5.3` 的维护成本。
- 接入 6-3 Config Client：为 `order`、`product` 增加 `bootstrap.yml`，通过 Eureka 服务名发现 `config` 并拉取配置。
- 接入 6-4 及之后的 Spring Cloud Bus / WebHooks，实现配置修改后的动态刷新。
- 为 Config Server 增加接口健康检查与仓库连通性检查，启动失败时快速定位 Git 路径或分支问题。
