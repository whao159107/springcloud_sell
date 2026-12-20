# 类目服务层（CategoryService）说明

> 分支：`product_4.6`

## 1. 概述

新增类目服务的业务层代码，封装按类目编号集合查询类目的能力：

| 文件 | 类型 | 说明 |
|---|---|---|
| `src/main/java/com/imooc/product/service/CategoryService.java` | 新增 | 类目服务接口，定义 `findByCategoryTypeIn()` |
| `src/main/java/com/imooc/product/service/impl/CategoryServiceImpl.java` | 新增 | 类目服务实现，调用 `ProductCategoryRepository` |

调用链：`CategoryService.findByCategoryTypeIn()` → `CategoryServiceImpl.findByCategoryTypeIn()` → `ProductCategoryRepository.findByCategoryTypeIn()` → `product_category` 表。

## 2. CategoryService 服务接口

文件：`src/main/java/com/imooc/product/service/CategoryService.java`

```java
package com.imooc.product.service;

import com.imooc.product.dataobject.ProductCategory;

import java.util.List;

/**
 * 类目
 * Created by 廖师兄
 * 2017-12-09 22:06
 */
public interface CategoryService {

    List<ProductCategory> findByCategoryTypeIn(List<Integer> categoryTypeList);
}
```

要点：

- `findByCategoryTypeIn(List<Integer> categoryTypeList)`：根据类目编号集合查询类目列表，返回 `ProductCategory` 集合；
- 入参 `categoryTypeList` 对应后续 `ProductController.list()` 中「获取类目 type 列表」的步骤结果。

## 3. CategoryServiceImpl 服务实现

文件：`src/main/java/com/imooc/product/service/impl/CategoryServiceImpl.java`

```java
package com.imooc.product.service.impl;

import com.imooc.product.dataobject.ProductCategory;
import com.imooc.product.repository.ProductCategoryRepository;
import com.imooc.product.service.CategoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 类目服务实现
 */
@Service
public class CategoryServiceImpl implements CategoryService {

    @Autowired
    private ProductCategoryRepository productCategoryRepository;

    @Override
    public List<ProductCategory> findByCategoryTypeIn(List<Integer> categoryTypeList) {
        return productCategoryRepository.findByCategoryTypeIn(categoryTypeList);
    }
}
```

要点：

- `@Service`：注册为 Spring Bean，供控制器或其他服务注入；
- `@Autowired`：注入 `ProductCategoryRepository`；
- `findByCategoryTypeIn(categoryTypeList)`：直接委托给仓储接口的方法名派生查询，等价于 `WHERE category_type IN (...)`；
- 与 `ProductServiceImpl` 采用相同的「接口 + `impl` 实现类」组织方式。

## 4. 验证

- `mvn compile`：编译通过；
- 类目仓储查询已由 `ProductCategoryRepositoryTest.findByCategoryTypeIn()` 覆盖（参见 `product-category-repository-test.md`）。
