# ProductController 商品列表接口（/product/list）实现与问题排查

> 分支：`product_4.6`
> 入口：`GET http://localhost:8081/product/list`

## 1. 概述

完善 `ProductController.list()`，串联商品服务、类目服务与 VO，对外返回按类目分组的在架商品列表，并排查了首次调用返回 `data: []` 的问题（商品表与类目表 `category_type` 不一致）。

本次涉及：

| 文件 | 类型 | 说明 |
|---|---|---|
| `src/main/java/com/imooc/product/controller/ProductController.java` | 修改 | 类路径加 `/product`，注入 `CategoryService`，实现完整 `list()` 流程 |
| `src/main/resources/application.yml` | 修改 | 临时开启 Hibernate 参数绑定日志，便于排查 SQL 参数 |
| 数据库 `SpringCloud_Sell.product_info` | 数据 | 将 `category_type` 由 `1` 修正为 `11`，与类目表一致 |

## 2. ProductController 代码

文件：`src/main/java/com/imooc/product/controller/ProductController.java`

```java
@RestController
@RequestMapping("/product")
public class ProductController {

    @Autowired
    private ProductService productService;

    @Autowired
    private CategoryService categoryService;

    /**
     * 1. 查询所有在架的商品
     * 2. 获取类目type列表
     * 3. 查询类目
     * 4. 构造数据
     */
    @GetMapping("/list")
    public ResultVO<ProductVO> list() {
        // 1. 查询所有在架的商品
        List<ProductInfo> productInfoList = productService.findUpAll();

        // 2. 获取类目type列表
        List<Integer> categoryTypeList = productInfoList.stream()
                .map(ProductInfo::getCategoryType)
                .collect(Collectors.toList());

        // 3. 从数据库查询类目
        List<ProductCategory> categoryList = categoryService.findByCategoryTypeIn(categoryTypeList);

        // 4. 构造数据
        List<ProductVO> productVOList = new ArrayList<>();
        for (ProductCategory productCategory : categoryList) {
            ProductVO productVO = new ProductVO();
            productVO.setCategoryName(productCategory.getCategoryName());
            productVO.setCategoryType(productCategory.getCategoryType());

            List<ProductInfoVO> productInfoVOList = new ArrayList<>();
            for (ProductInfo productInfo : productInfoList) {
                if (productInfo.getCategoryType().equals(productCategory.getCategoryType())) {
                    ProductInfoVO productInfoVO = new ProductInfoVO();
                    BeanUtils.copyProperties(productInfo, productInfoVO);
                    productInfoVOList.add(productInfoVO);
                }
            }
            productVO.setProductInfoVOList(productInfoVOList);
            productVOList.add(productVO);
        }

        ResultVO resultVO = new ResultVO();
        resultVO.setData(productVOList);
        resultVO.setCode(0);
        resultVO.setMsg("成功");
        return resultVO;
    }
}
```

要点：

- `@RequestMapping("/product")`：类级别路径，最终地址为 `GET /product/list`；
- 步骤 2 使用 Stream 提取去重前的 `categoryType` 列表（两条在架商品 → `[11, 11]`）；
- 步骤 4 双层循环按 `categoryType` 把商品归入对应类目，`BeanUtils.copyProperties` 将同名属性从 `ProductInfo` 拷贝到 `ProductInfoVO`（`productId`、`productName`、`productPrice`、`productDescription`、`productIcon`）；
- 返回体 `ResultVO` 与教程一致未写泛型（存在 unchecked 告警）。

## 3. 问题排查：接口返回 `data: []`

### 3.1 问题现象

访问 `http://localhost:8081/product/list` 返回：

```json
{"code":0,"msg":"成功","data":[]}
```

### 3.2 排查过程

数据库查询发现两张表的 `category_type` 不一致：

`product_info`：

| product_id | product_name | product_status | category_type |
|---|---|---|---|
| 157875196366160022 | 皮蛋粥 | 0（在架） | **1** |
| 157875227953464068 | 慕斯蛋糕 | 1（下架） | **1** |
| 164103465734242707 | 蜜汁鸡翅 | 0（在架） | **1** |

`product_category`：

| category_id | category_name | category_type |
|---|---|---|
| 1 | 热榜 | **11** |
| 2 | 好吃的 | **22** |

执行过程：

1. `findUpAll()` 查出在架商品皮蛋粥、蜜汁鸡翅，`categoryTypeList = [1, 1]`；
2. `findByCategoryTypeIn([1, 1])` 在 `product_category` 中查不到 `category_type = 1`，返回空列表；
3. 步骤 4 的循环一次都不执行，`productVOList` 为空，最终 `data: []`。

为什么之前的测试没有暴露：`ProductInfoRepositoryTest` 只查商品表，`ProductCategoryRepositoryTest` 查询的是 `11/12`，两者各自通过，未校验两表关联。

### 3.3 修复方式

执行 SQL 将商品表类目编号修正为与类目表一致：

```sql
UPDATE SpringCloud_Sell.product_info SET category_type = 11 WHERE category_type = 1;
```

验证数据：

```sql
SELECT product_id, product_name, product_status, category_type FROM SpringCloud_Sell.product_info;
SELECT category_id, category_name, category_type FROM SpringCloud_Sell.product_category;
```

修复后 3 条商品 `category_type` 均为 `11`，可直接刷新接口，无需重启应用。

## 4. 日志说明与参数调试

### 4.1 Hibernate SQL 日志

`application.yml` 中 `spring.jpa.show-sql: true` 会在每次请求时打印：

```sql
select ... from product_info productinf0_ where productinf0_.product_status=?
select ... from product_category productcat0_ where productcat0_.category_type in (? , ?)
```

- 第一条对应步骤 1 `findUpAll()`，参数为 `0`；
- 第二条对应步骤 3 `findByCategoryTypeIn()`，参数个数等于在架商品的 `category_type` 列表长度；
- 构造 VO 为纯内存操作，不会再发 SQL；
- 重复出现多组表示多次访问 `/product/list`。

日志中 `[trap-executor-0] c.n.d.s.r.aws.ConfigClusterResolver : Resolving eureka endpoints via configuration` 是 Eureka 客户端的定时刷新日志，属正常现象。

### 4.2 打印 SQL 参数值

`show-sql` 只打印占位符 `?` 不打印参数，`application.yml` 追加了参数绑定日志：

```yaml
logging:
  level:
    org.hibernate.type.descriptor.sql.BasicBinder: trace
```

重启后控制台会输出 `binding parameter [1] as [INTEGER] - [11]` 等参数值，便于核对查询条件。调试完成后可移除该配置或调整为 `info`。

## 5. 验证

- `mvn compile`：通过；
- 数据库更新后访问 `GET http://localhost:8081/product/list`，预期返回：

```json
{
  "code": 0,
  "msg": "成功",
  "data": [
    {
      "name": "热榜",
      "type": 11,
      "foods": [
        {"id": "157875196366160022", "name": "皮蛋粥", "price": 1.5, "description": "粥", "icon": "..."},
        {"id": "164103465734242707", "name": "蜜汁鸡翅", "price": 2.0, "description": "鸡翅", "icon": "..."}
      ]
    }
  ]
}
```

（`price`、`description`、`icon` 以数据库实际数据为准；下架商品「慕斯蛋糕」不应出现在结果中。）
