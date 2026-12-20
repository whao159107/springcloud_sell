# 商品服务层（ProductService）与测试说明

> 分支：`product_4.6`
> 测试类：`com.imooc.product.service.ProductServiceTest`

## 1. 概述

新增商品服务的业务层及配套代码，将「查询所有在架商品」从控制器下沉到服务层，并用枚举替代魔法数字：

| 文件 | 类型 | 说明 |
|---|---|---|
| `src/main/java/com/imooc/product/enums/ProductStatusEnum.java` | 新增 | 商品上下架状态枚举（0 在架 / 1 下架） |
| `src/main/java/com/imooc/product/service/ProductService.java` | 新增 | 商品服务接口，定义 `findUpAll()` |
| `src/main/java/com/imooc/product/service/impl/ProductServiceImpl.java` | 新增 | 商品服务实现，调用 `ProductInfoRepository` |
| `src/main/java/com/imooc/product/controller/ProductController.java` | 修改 | 添加 `@RestController`、`@GetMapping("/list")`，注入服务并对外暴露接口 |
| `src/test/java/com/imooc/product/service/ProductServiceTest.java` | 新增 | 验证 `findUpAll()` 能查询到在架商品 |

调用链：`ProductController.list()` → `ProductService.findUpAll()` → `ProductInfoRepository.findByProductStatus(0)` → `product_info` 表。

## 2. ProductStatusEnum 状态枚举

文件：`src/main/java/com/imooc/product/enums/ProductStatusEnum.java`

```java
package com.imooc.product.enums;

import lombok.Getter;

/**
 * 商品上下架状态
 * Created by 廖师兄
 * 2017-12-09 22:00
 */
@Getter
public enum ProductStatusEnum {
    UP(0, "在架"),
    DOWN(1, "下架"),
    ;

    private Integer code;

    private String message;

    ProductStatusEnum(Integer code, String message) {
        this.code = code;
        this.message = message;
    }
}
```

要点：

- `UP(0, "在架")`、`DOWN(1, "下架")`：与 `ProductInfo.productStatus` 字段含义对应（0 正常、1 下架）；
- `@Getter`：Lombok 生成 `getCode()` / `getMessage()`；
- 用枚举替代业务代码中的魔法数字 `0`，提高可读性。

## 3. ProductService 服务接口

文件：`src/main/java/com/imooc/product/service/ProductService.java`

```java
package com.imooc.product.service;

import com.imooc.product.dataobject.ProductInfo;

import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-09 21:57
 */
public interface ProductService {

    /**
     * 查询所有在架商品列表
     */
    List<ProductInfo> findUpAll();
}
```

要点：

- `findUpAll()`：查询所有状态为「在架」的商品列表，返回实体 `ProductInfo` 集合。

## 4. ProductServiceImpl 服务实现

文件：`src/main/java/com/imooc/product/service/impl/ProductServiceImpl.java`

```java
package com.imooc.product.service.impl;

import com.imooc.product.dataobject.ProductInfo;
import com.imooc.product.enums.ProductStatusEnum;
import com.imooc.product.repository.ProductInfoRepository;
import com.imooc.product.service.ProductService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-09 21:59
 */
@Service
public class ProductServiceImpl implements ProductService {

    @Autowired
    private ProductInfoRepository productInfoRepository;

    @Override
    public List<ProductInfo> findUpAll() {
        return productInfoRepository.findByProductStatus(ProductStatusEnum.UP.getCode());
    }
}
```

要点：

- `@Service`：注册为 Spring Bean，供 `ProductController` 等注入；
- `@Autowired`：注入 `ProductInfoRepository`；
- `findByProductStatus(ProductStatusEnum.UP.getCode())`：以 `ProductStatusEnum.UP.getCode()`（即 `0`）为条件，执行 JPA 方法名派生查询 `WHERE product_status = ?`。

## 5. ProductController 控制器

文件：`src/main/java/com/imooc/product/controller/ProductController.java`

```java
package com.imooc.product.controller;

import com.imooc.product.dataobject.ProductInfo;
import com.imooc.product.service.ProductService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-09 21:13
 */
@RestController
public class ProductController {

    @Autowired
    private ProductService productService;

    /**
     * 1. 查询所有在架的商品
     * 2. 获取类目type列表
     * 3. 查询类目
     * 4. 构造数据
     */
    @GetMapping("/list")
    public List<ProductInfo> list() {
        return productService.findUpAll();
    }
}
```

要点：

- `@RestController`：标识为 REST 控制器，方法返回值以 JSON 输出；
- `@GetMapping("/list")`：对外暴露 `GET /list` 接口；
- 当前仅实现第 1 步「查询所有在架的商品」，直接返回实体列表；后续步骤（取类目 type 列表、查询类目、构造 VO）留待后续迭代补充。

## 6. ProductServiceTest 测试类

文件：`src/test/java/com/imooc/product/service/ProductServiceTest.java`

```java
package com.imooc.product.service;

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
 * 2017-12-09 22:03
 */
@RunWith(SpringRunner.class)
@SpringBootTest
public class ProductServiceTest {

    @Autowired
    private ProductService productService;

    @Test
    public void findUpAll() throws Exception {
        List<ProductInfo> list = productService.findUpAll();
        Assert.assertTrue(list.size() > 0);
    }
}
```

要点：

- `@RunWith(SpringRunner.class)` + `@SpringBootTest`：启动 Spring Boot 测试上下文，加载 Eureka、JPA、数据源等配置，与项目现有仓储测试写法一致；
- `@Autowired`：注入 `ProductService`；
- `findUpAll()`：调用服务层查询在架商品；
- `Assert.assertTrue(list.size() > 0)`：断言查询结果不为空。

## 7. 运行前提与验证

运行前提：

- 本地 MySQL 已启动，`SpringCloud_Sell` 库存在；
- `product_info` 表已创建，且至少有一条 `product_status = 0` 的数据；
- 运行测试时 Eureka 服务端（`8761` 端口）已启动（测试上下文会注册到 Eureka）。

验证：

- `mvn compile`：编译通过；
- `mvn test -Dtest=ProductServiceTest`：测试通过，`Tests run: 1, Failures: 0, Errors: 0`；
- 控制台可见 Hibernate 生成的 SQL：

```sql
select ... from product_info productinf0_ where productinf0_.product_status=?
```

- 启动 `ProductApplication` 后访问 `GET http://localhost:8081/list`，可获取在架商品 JSON 列表。
