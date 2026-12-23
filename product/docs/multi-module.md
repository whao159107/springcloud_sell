# product 商品服务多模块改造说明

> 分支：`tongxin5.8`

## 1. 改造背景

改造前 `product` 是单模块 Spring Boot 工程，订单服务通过复制实体、DTO 和 Feign 接口来调用商品服务，存在以下问题：

1. 对外暴露数据库映射实体 `ProductInfo`，接口实现细节被外部感知；
2. `ProductInfo`、`CartDTO` 在商品服务与订单服务中重复定义，维护成本高；
3. `ProductClient` 定义在订单服务中，商品服务对外接口契约没有由商品服务维护。

本次按多模块方案将 `product` 拆分为 `common`、`client`、`server` 三个子模块。

## 2. 模块划分

![product 多模块依赖关系](pic/product-multi-module.svg)

| 模块 | 职责 | 主要类 |
|---|---|---|
| `product`（父 POM） | 聚合模块，统一依赖版本与子模块管理，`packaging=pom` | 无 |
| `product-common` | 服务间共享的传输对象 | `ProductInfoOutput`、`DecreaseStockInput` |
| `product-client` | 对外暴露的 Feign 客户端接口，供其他服务依赖 | `ProductClient` |
| `product-server` | 全部业务逻辑、控制器、服务、仓储、配置及启动类 | `ProductApplication`、`ProductController`、`ProductServiceImpl` 等 |

依赖方向：`product-client → product-common`，`product-server → product-common`。`product-server` 不依赖 `product-client`。

## 3. 工程结构

```text
product/
├── pom.xml
├── common/
│   ├── pom.xml
│   └── src/main/java/com/imooc/product/common/
│       ├── ProductInfoOutput.java
│       └── DecreaseStockInput.java
├── client/
│   ├── pom.xml
│   └── src/main/java/com/imooc/product/client/
│       └── ProductClient.java
└── server/
    ├── pom.xml
    ├── src/main/java/com/imooc/product/
    │   ├── ProductApplication.java
    │   ├── controller/
    │   ├── service/
    │   ├── repository/
    │   ├── dataobject/
    │   ├── VO/
    │   ├── enums/
    │   ├── exception/
    │   └── utils/
    └── src/main/resources/application.yml
```

原 `product/src` 下的源码、资源与测试已整体迁移到 `product/server/src`。

## 4. 各模块配置

### 4.1 父 POM

文件：`product/pom.xml`

- 继承 `spring-boot-starter-parent:2.4.2`；
- 通过 `dependencyManagement` 导入 `spring-cloud-dependencies:2020.0.6`；
- Java 版本 `1.8`，编码 `UTF-8`；
- `<modules>` 依次声明 `common`、`client`、`server`；
- `<packaging>pom</packaging>`。

### 4.2 product-common

文件：`product/common/pom.xml`

- 依赖 `org.projectlombok:lombok`，并设置 `<optional>true</optional>`；
- 仅存放共享数据结构，不依赖 Spring Web、JPA 等业务框架。

### 4.3 product-client

文件：`product/client/pom.xml`

- 依赖 `spring-cloud-starter-openfeign`；
- 依赖 `spring-boot-starter-web`，提供 Feign 接口中使用的 Web 注解；
- 依赖 `product-common`，使用共享 DTO。

### 4.4 product-server

文件：`product/server/pom.xml`

保留原业务依赖：Eureka Client、Spring Web、Spring Data JPA、MySQL 驱动、Lombok、Gson、Validation、JUnit/Vintage 测试依赖，并新增：

- `product-common` 依赖；
- `spring-boot-maven-plugin` 指定主类 `com.imooc.product.ProductApplication`。

## 5. 代码变更

### 5.1 共享对象（product-common）

| 类 | 说明 |
|---|---|
| `ProductInfoOutput` | 商品对外输出 DTO，字段：`productId`、`productName`、`productPrice`、`productStock`、`productDescription`、`productIcon`、`productStatus`、`categoryType` |
| `DecreaseStockInput` | 扣减库存入参 DTO，字段：`productId`、`productQuantity`，提供无参与带参构造器 |

### 5.2 Feign 客户端（product-client）

文件：`product/client/src/main/java/com/imooc/product/client/ProductClient.java`

```java
@FeignClient(name = "product")
public interface ProductClient {

    @GetMapping("/msg")
    String productMsg();

    @PostMapping("/product/listForOrder")
    List<ProductInfoOutput> listForOrder(@RequestBody List<String> productIdList);

    @PostMapping("/product/decreaseStock")
    void decreaseStock(@RequestBody List<DecreaseStockInput> decreaseStockInputList);
}
```

### 5.3 服务端适配（product-server）

| 文件 | 变更说明 |
|---|---|
| `controller/ProductController.java` | 返回列表由 `List<ProductInfo>` 改为 `List<ProductInfoOutput>`，通过 `BeanUtils.copyProperties` 转换；扣库存入参改为 `List<DecreaseStockInput>` |
| `service/ProductService.java` | `decreaseStock` 入参改为 `List<DecreaseStockInput>` |
| `service/impl/ProductServiceImpl.java` | 扣库存实现适配 `DecreaseStockInput` |
| `test/.../ProductServiceTest.java` | 测试构造参数改为 `DecreaseStockInput` |

已删除的原服务内冗余类：`product/server/src/main/java/com/imooc/product/dto/CartDTO.java`。

## 6. 构建与验证

在 `product` 目录执行：

```bash
mvn -DskipTests install
mvn test
```

验证结果：

- `mvn -DskipTests install` 成功，`product-common` 与 `product-client` 安装到本地仓库，供 `order-server` 引用；
- `ProductApplicationTests`、`ProductCategoryRepositoryTest`、`ProductInfoRepositoryTest`、`ProductServiceImplTest`、`ProductServiceTest` 共 7 个测试全部通过；
- 测试依赖本地 MySQL 数据库 `SpringCloud_Sell`。

## 7. 注意事项

- 订单服务需先获取 `product-common`、`product-client` 的安装产物（或从仓库拉取），再构建自身；
- `ProductInfoOutput` 作为对外契约，新增字段时需同步评估订单服务使用方；
- `product-client` 中也声明了 `spring-boot-starter-web`，用于支持 `@GetMapping`、`@PostMapping`、`@RequestBody` 等注解；
- 旧单模块构建产物 `product/target` 已清理，构建请在 `product` 父目录执行。
