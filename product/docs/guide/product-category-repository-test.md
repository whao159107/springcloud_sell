# ProductCategory 实体、仓储与测试说明

> 分支：`product_4.5`

## 1. 概述

补充商品类目相关的实体、JPA 仓储接口及单元测试：

- `ProductCategory`：商品类目 JPA 实体；
- `ProductCategoryRepository`：类目仓储接口，提供按类目编号集合查询的方法；
- `ProductCategoryRepositoryTest`：验证 `findByCategoryTypeIn` 方法名派生查询。

## 2. ProductCategory 实体

文件：`src/main/java/com/imooc/product/dataobject/ProductCategory.java`

```java
package com.imooc.product.dataobject;

import lombok.Data;

import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.Id;
import java.util.Date;

/**
 * Created by 廖师兄
 * 2017-12-09 21:37
 */
@Data
@Entity
public class ProductCategory {

    @Id
    @GeneratedValue
    private Integer categoryId;

    /** 类目名字. */
    private String categoryName;

    /** 类目编号. */
    private Integer categoryType;

    private Date createTime;

    private Date updateTime;
}
```

要点：

- `@Data`：Lombok 自动生成 getter/setter/toString 等方法；
- `@Entity`：JPA 实体，默认映射表名为 `product_category`；
- `@Id` + `@GeneratedValue`：主键 `categoryId` 使用自增策略；
- `categoryType` 为类目编号，用于与商品信息、类目查询关联。

## 3. ProductCategoryRepository 仓储接口

文件：`src/main/java/com/imooc/product/repository/ProductCategoryRepository.java`

```java
package com.imooc.product.repository;

import com.imooc.product.dataobject.ProductCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-09 21:41
 */
public interface ProductCategoryRepository extends JpaRepository<ProductCategory, Integer> {

    List<ProductCategory> findByCategoryTypeIn(List<Integer> categoryTypeList);
}
```

要点：

- 继承 `JpaRepository<ProductCategory, Integer>`，主键类型 `Integer` 与 `ProductCategory.categoryId` 对应；
- `findByCategoryTypeIn(List<Integer> categoryTypeList)` 是 Spring Data JPA 的方法名派生查询，等价于 `WHERE category_type IN (...)`，无需手动实现。

## 4. ProductCategoryRepositoryTest 测试类

文件：`src/test/java/com/imooc/product/repository/ProductCategoryRepositoryTest.java`

```java
package com.imooc.product.repository;

import com.imooc.product.dataobject.ProductCategory;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit4.SpringRunner;

import java.util.Arrays;
import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-09 21:43
 */
@RunWith(SpringRunner.class)
@SpringBootTest
public class ProductCategoryRepositoryTest {

    @Autowired
    private ProductCategoryRepository productCategoryRepository;

    @Test
    public void findByCategoryTypeIn() throws Exception {
        List<ProductCategory> list = productCategoryRepository.findByCategoryTypeIn(Arrays.asList(11, 12));
        Assert.assertTrue(list.size() > 0);
    }
}
```

要点：

- `@RunWith(SpringRunner.class)` + `@SpringBootTest`：启动 Spring Boot 测试上下文，加载 Eureka、JPA、数据源等配置；
- `@Autowired`：注入 `ProductCategoryRepository`；
- `findByCategoryTypeIn(Arrays.asList(11, 12))`：查询 `category_type` 为 `11` 或 `12` 的类目；
- `Assert.assertTrue(list.size() > 0)`：断言查询结果不为空。

## 5. 运行前提与验证

运行前提：

- 本地 MySQL 已启动，`SpringCloud_Sell` 库存在；
- `product_category` 表已创建；
- 表中存在 `category_type` 为 `11` 或 `12` 的数据，否则断言会失败。

验证：

- `mvn compile` 验证通过（exit=0）；
- `mvn test-compile` 验证测试类编译通过（exit=0）；
- 在 IDEA 中运行 `ProductCategoryRepositoryTest.findByCategoryTypeIn()` 即可验证查询结果。
