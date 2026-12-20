# 视图对象（VO）说明

> 分支：`product_4.6`
> 包路径：`com.imooc.product.VO`

## 1. 概述

新增商品服务对外返回的视图对象（VO），用于控制层组装 JSON 响应并隔离数据库实体字段：

| 文件 | 类型 | 说明 |
|---|---|---|
| `src/main/java/com/imooc/product/VO/ResultVO.java` | 新增 | HTTP 请求返回的最外层对象（通用泛型包装） |
| `src/main/java/com/imooc/product/VO/ProductVO.java` | 新增 | 类目分组视图对象（一个类目及其下商品列表） |
| `src/main/java/com/imooc/product/VO/ProductInfoVO.java` | 新增 | 单个商品视图对象 |

响应结构示意：

```json
{
  "code": 0,
  "msg": "成功",
  "data": [
    {
      "name": "热销榜",
      "type": 1,
      "foods": [
        {
          "id": "157875196366160022",
          "name": "皮蛋粥",
          "price": 1.5,
          "description": "粥",
          "icon": "http://..."
        }
      ]
    }
  ]
}
```

## 2. ResultVO 最外层对象

文件：`src/main/java/com/imooc/product/VO/ResultVO.java`

```java
package com.imooc.product.VO;

import lombok.Data;

/**
 * http请求返回的最外层对象
 * Created by 廖师兄
 * 2017-12-09 22:09
 */
@Data
public class ResultVO<T> {

    /**
     * 错误码
     */
    private Integer code;

    /**
     * 提示信息
     */
    private String msg;

    /**
     * 具体内容
     */
    private T data;
}
```

要点：

- 泛型 `T`：`data` 可承载任意业务数据类型（如 `List<ProductVO>`）；
- `code`：错误码（后续可用 `ResultEnum` 统一管理）；
- `msg`：提示信息；
- `data`：具体内容。

## 3. ProductVO 类目分组对象

文件：`src/main/java/com/imooc/product/VO/ProductVO.java`

```java
package com.imooc.product.VO;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-09 22:11
 */
@Data
public class ProductVO {

    @JsonProperty("name")
    private String categoryName;

    @JsonProperty("type")
    private Integer categoryType;

    @JsonProperty("foods")
    List<ProductInfoVO> productInfoVOList;
}
```

要点：

- `@JsonProperty`：指定序列化后的 JSON 字段名；
  - `categoryName` → `name`
  - `categoryType` → `type`
  - `productInfoVOList` → `foods`
- `productInfoVOList`：该分类下的商品列表，元素为 `ProductInfoVO`。

## 4. ProductInfoVO 商品对象

文件：`src/main/java/com/imooc/product/VO/ProductInfoVO.java`

```java
package com.imooc.product.VO;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.math.BigDecimal;

/**
 * Created by 廖师兄
 * 2017-12-09 22:14
 */
@Data
public class ProductInfoVO {

    @JsonProperty("id")
    private String productId;

    @JsonProperty("name")
    private String productName;

    @JsonProperty("price")
    private BigDecimal productPrice;

    @JsonProperty("description")
    private String productDescription;

    @JsonProperty("icon")
    private String productIcon;
}
```

要点：

- 仅暴露前端需要的字段，不包含库存、状态、类目编号、创建/更新时间等内部字段；
- `@JsonProperty` 映射：
  - `productId` → `id`
  - `productName` → `name`
  - `productPrice` → `price`
  - `productDescription` → `description`
  - `productIcon` → `icon`
- `productPrice` 使用 `BigDecimal`，避免金额精度丢失；
- 字段名与前端约定的小程序接口（`name` / `type` / `foods`、`id` / `price` / `description` / `icon`）保持一致。

## 5. 验证

- `mvn compile`：编译通过。
