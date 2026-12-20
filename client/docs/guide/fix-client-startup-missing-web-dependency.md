# Eureka 客户端启动失败修复说明

> 分支：`learn_3.3`

## 1. 问题现象

启动 `ClientApplication` 时应用无法启动，关键日志如下：

```text
WARN  s.c.a.AnnotationConfigApplicationContext : Exception encountered during context initialization
- cancelling refresh attempt: org.springframework.beans.factory.UnsatisfiedDependencyException:
Error creating bean with name 'org.springframework.cloud.netflix.eureka.EurekaClientAutoConfiguration$RefreshableEurekaClientConfiguration':
Unsatisfied dependency expressed through field 'optionalArgs';
nested exception is org.springframework.beans.factory.NoSuchBeanDefinitionException:
No qualifying bean of type 'com.netflix.discovery.AbstractDiscoveryClientOptionalArgs<?>' available
```

```text
***************************
APPLICATION FAILED TO START
***************************

Description:

Field optionalArgs in org.springframework.cloud.netflix.eureka.EurekaClientAutoConfiguration$RefreshableEurekaClientConfiguration
required a bean of type 'com.netflix.discovery.AbstractDiscoveryClientOptionalArgs' that could not be found.

Action:

Consider defining a bean of type 'com.netflix.discovery.AbstractDiscoveryClientOptionalArgs' in your configuration.
```

日志末尾的 `已与地址为 ''127.0.0.1:31318'，传输: '套接字'' 的目标虚拟机断开连接` 是应用启动失败退出后 IDEA 调试器连接断开的提示，不是独立问题。

## 2. 原因分析

### 2.1 依赖缺失

`client/pom.xml` 原先只有：

- `spring-cloud-starter-netflix-eureka-client`
- `spring-boot-starter-test`（test 作用域）

通过 `mvn dependency:tree` 确认，classpath 中同时缺少：

- `spring-web`（无 `org.springframework.web.client.RestTemplate`）
- Jersey（无 `com.sun.jersey.api.client.filter.ClientFilter`）
- `spring-webflux`（无 WebClient）

### 2.2 自动配置无法创建 OptionalArgs Bean

`spring-cloud-netflix-eureka-client:3.0.6` 中 `DiscoveryClientOptionalArgsConfiguration` 创建 `AbstractDiscoveryClientOptionalArgs` Bean 只有两个分支：

| Bean 方法 | 生效条件 | 创建的类型 |
|---|---|---|
| `restTemplateDiscoveryClientOptionalArgs` | classpath 存在 `org.springframework.web.client.RestTemplate`（且无 Jersey、未开启 webclient） | `RestTemplateDiscoveryClientOptionalArgs` |
| `discoveryClientOptionalArgs` | classpath 存在 `com.sun.jersey.api.client.filter.ClientFilter` | `MutableDiscoveryClientOptionalArgs`（Jersey 实现） |

（另有 `eureka.client.webclient.enabled=true` 时依赖 WebClient / `spring-webflux` 的分支。）

上述条件均不满足，容器中不存在 `AbstractDiscoveryClientOptionalArgs` Bean；而 `RefreshableEurekaClientConfiguration` 的 `optionalArgs` 字段是必需注入，于是启动失败。

## 3. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `pom.xml` | 修改 | 依赖中新增 `spring-boot-starter-web` |

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-netflix-eureka-client</artifactId>
</dependency>

<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
</dependency>
```

- 引入 `spring-web`，提供 `RestTemplate`，使 `restTemplateDiscoveryClientOptionalArgs` 分支生效；
- 版本由 `spring-boot-dependencies` 统一管理，无需显式指定；
- 该模块作为 Web 服务运行，本身也需要 Web 能力。

## 4. 验证结果

在 Eureka 服务端已运行于 `8761` 端口的前提下启动 `ClientApplication`，日志关键行：

```text
DiscoveryClientOptionalArgsConfiguration : Eureka HTTP Client uses RestTemplate.
DiscoveryClient_UNKNOWN/by5: registering service...
Tomcat started on port(s): 8080 (http) with context path ''
DiscoveryClient_UNKNOWN/by5 - registration status: 204
Started ClientApplication in 9.628 seconds
```

- `mvn compile` 成功，构建 classpath 中已包含 `spring-web-5.3.3.jar`；
- 客户端使用 RestTemplate 作为 Eureka HTTP 客户端，启动成功并监听 `8080`；
- 向 Eureka 注册成功（HTTP 204）；
- 验证完成后已停止测试进程，`8080` 端口释放。

## 5. 说明与后续建议

- 不建议按日志 Action 提示手动定义 `AbstractDiscoveryClientOptionalArgs` Bean，根本问题是缺少 Web 依赖。
- 备选方案：引入 `spring-boot-starter-webflux` 并配置 `eureka.client.webclient.enabled: true`，或引入 Jersey 依赖；推荐使用 `spring-boot-starter-web`。
- 验证时服务名仍为 `UNKNOWN`，后续已通过 `spring.application.name: client` 配置，详见 `configure-eureka-client.md`。
- `pom.xml` 中 `spring-boot-maven-plugin` 仍有 `<skip>true</skip>`，命令行 `mvn spring-boot:run` 会被跳过；可在 IDEA 中运行启动类或移除该配置。
- 当前改动尚未提交，后续随 `learn_3.3` 分支一并提交。
