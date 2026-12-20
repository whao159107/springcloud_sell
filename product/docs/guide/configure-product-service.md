# 商品服务（product）配置与编码变更说明

> 分支：`product_4.5`

## 1. 变更概述

搭建 `product` 商品服务模块：作为 Eureka 客户端注册到注册中心，接入 Spring Web、Spring Data JPA 与 MySQL，配置数据源与端口，并新增商品控制器骨架与商品信息实体。

## 2. 变更内容

| 文件 | 变更类型 | 说明 |
|---|---|---|
| `pom.xml` | 修改 | 新增 Web、JPA、MySQL 驱动、Lombok 依赖 |
| `src/main/resources/application.yml` | 新增 | 应用名、Eureka 注册地址、数据源、JPA 与端口配置 |
| `src/main/java/com/imooc/product/controller/ProductController.java` | 新增 | 商品控制器骨架 |
| `src/main/java/com/imooc/product/dataobject/ProductInfo.java` | 新增 | 商品信息 JPA 实体 |
| `src/main/java/com/imooc/product/repository/ProductInfoRepository.java` | 新增 | 商品信息 JPA 仓储接口 |
| `README.md` | 新增 | 模块说明、技术栈与运行方式 |

### 2.1 pom.xml 依赖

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
    <artifactId>spring-boot-starter-test</artifactId>
    <scope>test</scope>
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
```

- `spring-boot-starter-web`：提供 `RestTemplate` 供 Eureka 客户端使用，并支持 Web 服务（缺少时 Eureka 客户端启动会因找不到 `AbstractDiscoveryClientOptionalArgs` 而失败，与 `client` 模块问题相同）。
- `spring-boot-starter-data-jpa`：解析版本 `2.4.2`，引入 Hibernate `5.4.27.Final`。
- `mysql-connector-java`：解析版本 `8.0.22`。
- `lombok`：版本由 `spring-boot-dependencies` 管理，供实体类 `@Data` 生成 getter/setter。

### 2.2 application.yml

```yaml
spring:
  application:
    name: product
  datasource:
    driver-class-name: com.mysql.cj.jdbc.Driver
    username: root
    password: 123456
    url: jdbc:mysql://127.0.0.1/SpringCloud_Sell?characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai
  jpa:
    show-sql: true
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
server:
  port: 8081
```

配置项说明：

| 配置项 | 值 | 作用 |
|---|---|---|
| `spring.application.name` | `product` | 注册到 Eureka 的服务名 |
| `spring.datasource.driver-class-name` | `com.mysql.cj.jdbc.Driver` | MySQL 8 驱动类名（原 `com.mysql.jdbc.Driver` 已废弃并会告警） |
| `spring.datasource.username` / `password` | `root` / `123456` | 数据库账号密码 |
| `spring.datasource.url` | `jdbc:mysql://127.0.0.1/SpringCloud_Sell?characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai` | 数据库连接地址，`serverTimezone` 解决 MySQL 服务端时区 `中国标准时间` 无法识别的问题 |
| `spring.jpa.show-sql` | `true` | 控制台打印 SQL |
| `eureka.client.service-url.defaultZone` | `http://localhost:8761/eureka/` | Eureka 注册中心地址 |
| `server.port` | `8081` | 服务端口，与 `client` 默认的 `8080` 互不冲突，可同时启动 |

### 2.3 ProductController

`com.imooc.product.controller.ProductController` 为控制器骨架，包含 `list()` 方法及业务步骤注释：

```java
package com.imooc.product.controller;

public class ProductController {

    /**
     * 1. 查询所有在架的商品
     * 2. 获取类目type列表
     * 3. 查询类目
     * 4. 构造数据
     */
    public void list() {

    }
}
```

### 2.4 ProductInfo

`com.imooc.product.dataobject.ProductInfo` 为商品信息实体：

```java
@Data
//@Table(name = "T_proxxx")
@Entity
public class ProductInfo {

    @Id
    private String productId;

    /** 名字. */
    private String productName;

    /** 单价. */
    private BigDecimal productPrice;

    /** 库存. */
    private Integer productStock;

    /** 描述. */
    private String productDescription;

    /** 小图. */
    private String productIcon;

    /** 状态, 0正常1下架. */
    private Integer productStatus;

    /** 类目编号. */
    private Integer categoryType;

    private Date createTime;

    private Date updateTime;
}
```

- `@Data`：Lombok 自动生成 getter/setter/toString 等方法。
- `@Entity`：JPA 实体；`@Table` 当前为注释状态，Hibernate 默认映射表名为 `product_info`（驼峰转下划线）。
- `@Id`：主键为 `productId`。

### 2.5 ProductInfoRepository

`com.imooc.product.repository.ProductInfoRepository` 为商品信息仓储接口：

```java
package com.imooc.product.repository;

import com.imooc.product.dataobject.ProductInfo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-09 21:29
 */
public interface ProductInfoRepository extends JpaRepository<ProductInfo, String> {

    List<ProductInfo> findByProductStatus(Integer productStatus);
}
```

- 继承 `JpaRepository<ProductInfo, String>`，其中主键类型 `String` 与 `ProductInfo.productId` 对应；
- `findByProductStatus(Integer productStatus)` 是 Spring Data JPA 的方法名派生查询，等价于 `WHERE product_status = ?`；该方法无需手动实现，由 Spring Data JPA / Hibernate 解析方法名生成对应查询；
- `mvn compile` 验证通过。

## 3. 使用方式

前提：

- Eureka 服务端 `eurkea` 已启动（`8761` 端口）；
- 本地 MySQL 已启动，并存在数据库 `SpringCloud_Sell`。

```bash
# 1. 启动 eurkea（8761）
# 2. 启动 product
cd product
# 在 IDEA 中运行 ProductApplication，或使用 mvn spring-boot:run（需处理 skip 配置）
```

验证：

- 服务监听 `8081` 端口；
- 浏览器访问 `http://localhost:8761`，控制台应出现 `PRODUCT` 服务实例；
- 控制台可看到 JPA 打印的 SQL（`spring.jpa.show-sql: true`）。

## 4. 说明与后续建议

- 驱动类已使用 MySQL 8 推荐的 `com.mysql.cj.jdbc.Driver`（`com.mysql.jdbc.Driver` 在 Connector/J 8.0.22 中已废弃）。
- JDBC URL 已追加 `serverTimezone=Asia/Shanghai`，避免启动报 `The server time zone value '中国标准时间' is unrecognized` 导致连接池初始化失败（也可使用 `GMT%2B8` 或调整 MySQL 服务端时区）。
- `ProductController` 尚未添加 `@RestController`、`@GetMapping` 等注解，当前不对外暴露 HTTP 接口，后续编码时补充。
- `ProductInfo` 的 `@Table` 暂未启用，若数据库表名与默认的 `product_info` 不一致，取消注释并填写实际表名。
- `pom.xml` 中 `spring-boot-maven-plugin` 配置了 `<skip>true</skip>`，命令行 `mvn spring-boot:run` 会被跳过；可在 IDEA 中直接运行 `ProductApplication`，或移除该配置。
- `product/.codegraph/` 等工具缓存目录不纳入提交。
- 当前改动尚未提交，后续随 `product_4.5` 分支一并提交。

## 5. 问题记录：MySQL 时区无法识别导致启动失败

### 5.1 问题现象

启动 `ProductApplication` 时日志出现驱动废弃告警与连接池初始化异常，应用退出（退出代码 1）：

```text
Loading class `com.mysql.jdbc.Driver'. This is deprecated. The new driver class is `com.mysql.cj.jdbc.Driver'.
WARN  com.zaxxer.hikari.util.DriverDataSource : Registered driver with driverClassName=com.mysql.jdbc.Driver was not found, trying direct instantiation.
ERROR com.zaxxer.hikari.pool.HikariPool        : HikariPool-1 - Exception during pool initialization.

java.sql.SQLException: The server time zone value '中国标准时间' is unrecognized or represents more than one time zone.
You must configure either the server or JDBC driver (via the 'serverTimezone' configuration property) ...
Caused by: com.mysql.cj.exceptions.InvalidConnectionAttributeException: The server time zone value '中国标准时间' is unrecognized ...

ERROR j.LocalContainerEntityManagerFactoryBean : Failed to initialize JPA EntityManagerFactory: Unable to create requested service [org.hibernate.engine.jdbc.env.spi.JdbcEnvironment]
Caused by: org.hibernate.HibernateException: Access to DialectResolutionInfo cannot be null when 'hibernate.dialect' not set
```

### 5.2 原因分析

- MySQL 服务端返回的时区为 `中国标准时间`（CST），`mysql-connector-java:8.0.22` 无法识别该时区名，连接在此阶段失败。
- `HikariPool` 初始化失败后，Hibernate 无法获取数据库连接以推断方言（`Access to DialectResolutionInfo cannot be null`），`entityManagerFactory` 创建失败，属于次生错误。
- `com.mysql.jdbc.Driver` 为 Connector/J 8 中已废弃的旧驱动类名，会触发废弃告警及 `Registered driver ... was not found` 警告。

### 5.3 修复方式

修改 `src/main/resources/application.yml` 数据源配置：

```yaml
spring:
  datasource:
    driver-class-name: com.mysql.cj.jdbc.Driver
    username: root
    password: 123456
    url: jdbc:mysql://127.0.0.1/SpringCloud_Sell?characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai
```

- 驱动类改为 `com.mysql.cj.jdbc.Driver`；
- JDBC URL 追加 `&serverTimezone=Asia/Shanghai`（也可使用 `GMT%2B8`，或调整 MySQL 服务端 `default-time-zone`）。

### 5.4 后续注意

- 时区问题解决后连接才会真正建立；若本地 MySQL 尚未创建 `SpringCloud_Sell` 数据库，启动会继续报 `Unknown database 'SpringCloud_Sell'`，需要先创建数据库并导入建表 SQL。
- 日志末尾 `已与目标虚拟机断开连接` 与应用退出代码 1 是启动失败后进程退出、IDEA 调试器断开的连带现象。
