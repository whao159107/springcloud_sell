# order 订单服务模块配置说明

> 分支：`order_4.9`

## 1. 概述

`order` 订单服务模块作为 Eureka 客户端注册到注册中心，接入 Spring Web、Spring Data JPA 与 MySQL，配置数据源与端口，为后续订单业务实体、仓储与接口开发做准备。

| 文件 | 类型 | 说明 |
|---|---|---|
| `order/pom.xml` | 修改 | 补充 Web、JPA、MySQL 驱动、Lombok 依赖 |
| `order/src/main/resources/application.yml` | 新增 | 应用名、数据源、Eureka、端口配置 |
| `order/src/main/java/com/imooc/order/OrderApplication.java` | 已有 | Spring Boot 启动类（IDEA 脚手架生成） |
| `order/src/test/java/com/imooc/order/OrderApplicationTests.java` | 已有 | 上下文加载测试（JUnit 5） |

## 2. pom.xml 依赖

在原有依赖基础上补充：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-netflix-eureka-client</artifactId>
</dependency>

<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
</dependency>

<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-jpa</artifactId>
</dependency>

<dependency>
    <groupId>mysql</groupId>
    <artifactId>mysql-connector-java</artifactId>
</dependency>

<dependency>
    <groupId>org.projectlombok</groupId>
    <artifactId>lombok</artifactId>
</dependency>

<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-test</artifactId>
    <scope>test</scope>
</dependency>
```

要点：

- `spring-boot-starter-web`：Eureka 客户端需要 `RestTemplate`，缺少时启动可能因找不到 `AbstractDiscoveryClientOptionalArgs` 失败（与 `product` 模块一致），同时提供 Web 能力；
- `spring-boot-starter-data-jpa` + `mysql-connector-java`：接入 MySQL，供后续订单实体与仓储使用；
- `lombok`：供实体类 `@Data` 等注解使用。

## 3. application.yml

文件：`order/src/main/resources/application.yml`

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
server:
  port: 8082
```

配置项说明：

| 配置项 | 值 | 作用 |
|---|---|---|
| `spring.application.name` | `order` | 注册到 Eureka 的服务名 |
| `spring.datasource.driver-class-name` | `com.mysql.cj.jdbc.Driver` | MySQL 8 驱动类名（旧 `com.mysql.jdbc.Driver` 已废弃） |
| `spring.datasource.username` / `password` | `root` / `123456` | 数据库账号密码 |
| `spring.datasource.url` | `jdbc:mysql://127.0.0.1:3306/SpringCloud_Sell?characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai` | 数据库连接地址，`serverTimezone` 规避中文时区 `中国标准时间` 无法识别的问题 |
| `eureka.client.service-url.defaultZone` | `http://localhost:8761/eureka/` | Eureka 注册中心地址 |
| `server.port` | `8082` | 服务端口，避开 `client`（8080）与 `product`（8081） |

## 4. 验证

- `mvn compile`：编译通过（exit=0）。

## 5. 说明与后续建议

- 启动前提：`eurkea` 服务端已启动（`8761`），本地 MySQL 已创建 `SpringCloud_Sell` 数据库。
- `pom.xml` 中 `spring-boot-maven-plugin` 配置了 `<skip>true</skip>`，命令行 `mvn spring-boot:run` 会被跳过，可在 IDEA 中直接运行 `OrderApplication`，或移除该配置。
- 后续开发订单相关实体、仓储时，可在 `application.yml` 中补充 `spring.jpa.show-sql: true` 便于调试。
