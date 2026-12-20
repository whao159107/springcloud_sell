# ProductInfoRepository 测试说明

> 分支：`product_4.5`
> 测试类：`com.imooc.product.repository.ProductInfoRepositoryTest`

## 1. 概述

新增 `ProductInfoRepository` 的单元测试，验证 Spring Data JPA 方法名派生查询 `findByProductStatus(0)` 能正确查询到正常状态的商品数据。

## 2. 被测接口 ProductInfoRepository

文件：`src/main/java/com/imooc/product/repository/ProductInfoRepository.java`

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

要点：

- 继承 `JpaRepository<ProductInfo, String>`，其中主键类型 `String` 与 `ProductInfo.productId` 对应；
- `findByProductStatus(Integer productStatus)` 是 Spring Data JPA 的方法名派生查询，等价于 `WHERE product_status = ?`；该方法无需手动实现，由 Spring Data JPA / Hibernate 解析方法名生成对应查询。

## 3. 测试代码

文件：`src/test/java/com/imooc/product/repository/ProductInfoRepositoryTest.java`

```java
package com.imooc.product.repository;

import com.imooc.product.dataobject.ProductInfo;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit4.SpringRunner;

import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-09 21:32
 */
@RunWith(SpringRunner.class)
@SpringBootTest
public class ProductInfoRepositoryTest {

    @Autowired
    private ProductInfoRepository productInfoRepository;

    @Test
    public void findByProductStatus() throws Exception {
        List<ProductInfo> list = productInfoRepository.findByProductStatus(0);
        Assert.assertTrue(list.size() > 0);
    }
}
```

要点：

- `@RunWith(SpringRunner.class)` + `@SpringBootTest`：启动 Spring Boot 测试上下文，加载 Eureka、JPA、数据源等配置；
- `@Autowired`：注入 `ProductInfoRepository`；
- `findByProductStatus(0)`：查询 `product_status = 0`（正常状态）的商品；
- `Assert.assertTrue(list.size() > 0)`：断言查询结果不为空。

## 4. 测试依赖

`pom.xml` 中补充了 JUnit 4 相关测试依赖：

```xml
<dependency>
    <groupId>junit</groupId>
    <artifactId>junit</artifactId>
    <scope>test</scope>
</dependency>

<dependency>
    <groupId>org.junit.vintage</groupId>
    <artifactId>junit-vintage-engine</artifactId>
    <scope>test</scope>
</dependency>
```

说明：Spring Boot 2.4.2 的 `spring-boot-starter-test` 默认只包含 JUnit 5（Jupiter），而该测试使用 JUnit 4 的 `@RunWith(SpringRunner.class)`、`org.junit.Test` 写法，因此需要补充 JUnit 4 与 vintage 引擎以支持测试编译和运行。

## 5. 运行前提

- 本地 MySQL 已启动，且 `SpringCloud_Sell` 库存在；
- `product_info` 表已创建；
- 表中至少有一条 `product_status = 0` 的数据。

## 6. 运行结果

在 IDEA 中运行 `ProductInfoRepositoryTest.findByProductStatus()`，测试通过。控制台可见 Hibernate 生成的 SQL 及查询结果 `list.size = 2`：

![ProductInfoRepositoryTest 测试通过](pic/product-info-repository-test.png)
