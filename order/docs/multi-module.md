# order 订单服务多模块改造说明

> 分支：`tongxin5.8`

## 1. 改造背景

商品服务已拆分为 `product-common`、`product-client`、`product-server`，对外契约与共享对象改由商品服务维护。订单服务需要同步调整为多模块结构，并改用商品服务提供的 Feign 客户端与共享 DTO，移除订单服务内重复定义的 `ProductClient`、`ProductInfo`、`CartDTO`。

## 2. 模块划分

![order 多模块依赖关系](pic/order-multi-module.svg)

| 模块 | 职责 | 说明 |
|---|---|---|
| `order`（父 POM） | 聚合模块，统一依赖版本与子模块管理，`packaging=pom` | 无 |
| `order-client` | 对外接口模块（预留） | 当前为空模块 |
| `order-common` | 公共对象模块（预留） | 当前为空模块 |
| `order-server` | 全部订单业务逻辑、控制器、服务、仓储、配置及启动类 | `OrderApplication`、`OrderController`、`ClientController`、`OrderServiceImpl` 等 |

`order-server` 当前不依赖 `order-client` 与 `order-common`，其跨服务依赖指向商品服务的 `product-client`、`product-common`。

## 3. 工程结构

```text
order/
├── pom.xml
├── client/
│   └── pom.xml
├── common/
│   └── pom.xml
└── server/
    ├── pom.xml
    ├── src/main/java/com/imooc/order/
    │   ├── OrderApplication.java
    │   ├── controller/
    │   ├── service/
    │   ├── repository/
    │   ├── dataobject/
    │   ├── dto/
    │   ├── VO/
    │   ├── converter/
    │   ├── form/
    │   ├── enums/
    │   ├── exception/
    │   └── utils/
    └── src/main/resources/application.yml
```

原 `order/src` 下的源码、资源与测试已整体迁移到 `order/server/src`。

## 4. 各模块配置

### 4.1 父 POM

文件：`order/pom.xml`

- 继承 `spring-boot-starter-parent:2.4.2`；
- 通过 `dependencyManagement` 导入 `spring-cloud-dependencies:2020.0.6`；
- Java 版本 `1.8`，编码 `UTF-8`；
- `<modules>` 依次声明 `client`、`common`、`server`；
- `<packaging>pom</packaging>`。

### 4.2 order-client / order-common

文件：`order/client/pom.xml`、`order/common/pom.xml`

- 均继承父 POM `order`；
- 当前不包含业务类与额外依赖，作为后续扩展预留模块。

### 4.3 order-server

文件：`order/server/pom.xml`

保留订单业务依赖：Eureka Client、Spring Web、Spring Data JPA、Validation、Gson、MySQL 驱动、Lombok、JUnit/Vintage 测试依赖，并新增：

```xml
<dependency>
    <groupId>com.imooc</groupId>
    <artifactId>product-common</artifactId>
    <version>0.0.1-SNAPSHOT</version>
</dependency>
<dependency>
    <groupId>com.imooc</groupId>
    <artifactId>product-client</artifactId>
    <version>0.0.1-SNAPSHOT</version>
</dependency>
```

- `spring-boot-maven-plugin` 指定主类 `com.imooc.order.OrderApplication`；
- 引用商品服务模块时需先安装 `product-common`、`product-client` 到本地或远程仓库。

## 5. 代码变更

### 5.1 启动类

文件：`order/server/src/main/java/com/imooc/order/OrderApplication.java`

```java
@EnableFeignClients(basePackages = "com.imooc.product.client")
```

### 5.2 改用商品服务客户端与共享 DTO

| 文件 | 变更说明 |
|---|---|
| `controller/ClientController.java` | 移除本地 `ProductClient` 引用，改用 `com.imooc.product.client.ProductClient`；返回值使用 `ProductInfoOutput` |
| `service/impl/OrderServiceImpl.java` | 使用 `ProductInfoOutput` 与 `DecreaseStockInput` 调用商品服务 |
| `OrderApplication.java` | 指定 Feign 扫描包为 `com.imooc.product.client` |

已删除的订单服务内重复类：

- `order/server/src/main/java/com/imooc/order/client/ProductClient.java`（并删除空目录 `client`）；
- `order/server/src/main/java/com/imooc/order/dataobject/ProductInfo.java`；
- `order/server/src/main/java/com/imooc/order/dto/CartDTO.java`。

## 6. 构建与验证

先构建并安装商品服务模块：

```bash
cd product
mvn -DskipTests install
```

再构建并测试订单服务：

```bash
cd order
mvn -DskipTests package
mvn test
```

验证结果：

- `order` 的 `mvn -DskipTests package` 成功；
- `OrderApplicationTests`、`OrderDetailRepositoryTest`、`OrderMasterRepositoryTest` 共 3 个测试全部通过；
- 测试依赖本地 MySQL 数据库 `SpringCloud_Sell` 与 Eureka 相关配置。

## 7. 注意事项

- `order-client`、`order-common` 故意保留为空工程，与课程多模块拆分方案一致；
- 若后续订单服务需要对外暴露 Feign 接口或共享 DTO，再在对应模块中补充代码；
- 修改商品服务接口或共享 DTO 后，需先重新安装 `product-common`、`product-client`，订单服务再重新构建；
- 旧单模块构建产物 `order/target` 已清理，构建请在 `order` 父目录执行。
