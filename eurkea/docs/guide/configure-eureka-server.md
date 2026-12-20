# Eureka 服务端配置变更说明

> 提交：`0a18fcb Configure Eureka server on port 8761 and add README`
> 分支：`learn_3.2`

## 1. 变更概述

将 `eurkea` 模块由「仅引入 Eureka Server 依赖的空工程」配置为可运行的 Eureka 注册中心，监听 `8761` 端口，并补充项目 README。

## 2. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `src/main/java/com/imooc/eurkea/EurkeaApplication.java` | 修改 | 启动类新增 `@EnableEurekaServer` |
| `src/main/resources/application.yml` | 新增 | Eureka 服务端与端口配置 |
| `README.md` | 新增 | 项目说明、技术栈与运行方式 |

### 2.1 启动类

```java
@SpringBootApplication
@EnableEurekaServer
public class EurkeaApplication {
    public static void main(String[] args) {
        SpringApplication.run(EurkeaApplication.class, args);
    }
}
```

- `@EnableEurekaServer`：启用 Eureka 服务端自动配置，提供注册中心与控制台。
- 缺少该注解时工程只是普通 Spring Boot 应用，不会提供注册中心能力。

### 2.2 application.yml

```yaml
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
    register-with-eureka: false
spring:
  application:
    name: eureka
server:
  port: 8761
```

配置项说明：

| 配置项 | 值 | 作用 |
|---|---|---|
| `server.port` | `8761` | 应用监听端口，Eureka 常规端口 |
| `spring.application.name` | `eureka` | 应用名称 |
| `eureka.client.service-url.defaultZone` | `http://localhost:8761/eureka/` | Eureka 服务端地址 |
| `eureka.client.register-with-eureka` | `false` | 服务端自身不向自己注册 |

## 3. 使用方式

```bash
# 在 eurkea 目录执行
mvn spring-boot:run
```

验证：

- 浏览器访问 `http://localhost:8761`，应看到 Eureka 控制台页面。
- 其他微服务客户端配置 `defaultZone: http://localhost:8761/eureka/` 后即可注册。

## 4. 说明与后续建议

- 当前配置未显式设置 `eureka.client.fetch-registry`（默认 `true`），单机服务端场景建议设为 `false`，避免无意义的注册表拉取。
- 当前未开启安全认证，仅建议用于本地开发/学习环境；生产环境需结合 Spring Security 或网关鉴权。
- `eurkea/.codegraph/` 为 codegraph 生成的索引目录，未纳入本次提交。
