# 商品服务分层调用分析

> 模块：`product`
> 入口：`GET /product/list`、`POST /product/listForOrder`、`POST /product/decreaseStock`、`GET /msg`
> 分析范围：`ProductController` / `ServerController` → `ProductService` / `CategoryService` → 实现类 → `Repository` → JPA 实体；辅助 `DTO` / `VO` / `Enum` / `Exception`

---

## 1. 概述

`product` 模块采用典型的 Spring Boot + Spring Data JPA 分层结构，提供商品查询与扣库存能力：

- `ProductController`：
  - `GET /product/list`：查询所有在架商品，按类目分组组装 VO 返回给前端；
  - `POST /product/listForOrder`：按商品 ID 列表批量查询商品，供 order 服务 Feign 调用；
  - `POST /product/decreaseStock`：按购物车明细扣减库存，供 order 服务 Feign 调用。
- `ServerController`：`GET /msg` 返回固定文本，用于跨服务调用探测。

分层调用关系：

```text
HTTP GET /product/list
  → ProductController
    → ProductService（接口）→ ProductServiceImpl → ProductInfoRepository → ProductInfo（JPA 实体）→ product_info 表
    → CategoryService（接口）→ CategoryServiceImpl → ProductCategoryRepository → ProductCategory（JPA 实体）→ product_category 表

HTTP POST /product/listForOrder（order 服务 Feign 调用）
  → ProductController.listForOrder()
    → ProductService.findList()
      → ProductServiceImpl.findList()
        → ProductInfoRepository.findByProductIdIn()
          → ProductInfo → product_info 表

HTTP POST /product/decreaseStock（order 服务 Feign 调用）
  → ProductController.decreaseStock()
    → ProductService.decreaseStock()
      → ProductServiceImpl.decreaseStock()
        → ProductInfoRepository.findById() / save()
          → ProductInfo → product_info 表
```

核心文件：

| 层 | 文件 | 职责 |
|---|---|---|
| Controller | `controller/ProductController.java` | 商品列表组装、批量查商品、扣库存 |
| Controller | `controller/ServerController.java` | `GET /msg` 探测接口 |
| Service 接口 | `service/ProductService.java` | 定义 `findUpAll`、`findList`、`decreaseStock` |
| Service 接口 | `service/CategoryService.java` | 定义「按类目编号集合查询类目」 |
| Service 实现 | `service/impl/ProductServiceImpl.java` | 调用商品 Repository，扣库存校验与保存 |
| Service 实现 | `service/impl/CategoryServiceImpl.java` | 调用类目 Repository |
| Repository | `repository/ProductInfoRepository.java` | 商品表数据访问：`findByProductStatus`、`findByProductIdIn` |
| Repository | `repository/ProductCategoryRepository.java` | 类目表数据访问：`findByCategoryTypeIn` |
| JPA 实体 | `dataobject/ProductInfo.java` | 映射 `product_info` 表 |
| JPA 实体 | `dataobject/ProductCategory.java` | 映射 `product_category` 表 |
| DTO | `dto/CartDTO.java` | 扣库存请求明细（`productId`、`productQuantity`） |
| VO | `VO/ResultVO.java`、`VO/ProductVO.java`、`VO/ProductInfoVO.java` | 统一响应结构与前端展示字段 |
| 枚举 | `enums/ProductStatusEnum.java`、`enums/ResultEnum.java` | 商品上下架状态、业务错误码 |
| 异常 | `exception/ProductException.java` | 扣库存业务异常（商品不存在、库存有误） |
| 工具 | `utils/ResultVOUtil.java` | 构造成功响应 `ResultVO` |

请求示例：

```bash
# 在架商品列表（按类目分组）
curl http://localhost:8080/product/list

# 按商品 ID 批量查询（POST + JSON 数组）
curl -X POST http://localhost:8080/product/listForOrder \
  -H "Content-Type: application/json" \
  -d '["157875196366160022","164103465734242707"]'

# 扣库存（POST + JSON 数组）
curl -X POST http://localhost:8080/product/decreaseStock \
  -H "Content-Type: application/json" \
  -d '[{"productId":"157875196366160022","productQuantity":2}]'

# 探测接口
curl http://localhost:8080/msg
```

## 2. 分层架构图

![商品服务分层架构](pic/ProductService_layered.svg)

图中实线表示调用与数据访问方向，虚线表示辅助依赖：Controller 使用 VO / ResultVOUtil 组装响应，`ProductServiceImpl` 使用状态枚举作为查询条件并在校验失败时抛出 `ProductException`。

## 3. 各层分析

### 3.1 Controller 层

文件：`src/main/java/com/imooc/product/controller/ProductController.java:30-93`

```java
@RestController
@RequestMapping("/product")
public class ProductController {

    @Autowired
    private ProductService productService;

    @Autowired
    private CategoryService categoryService;

    @GetMapping("/list")
    public ResultVO<ProductVO> list() {
        List<ProductInfo> productInfoList = productService.findUpAll();

        List<Integer> categoryTypeList = productInfoList.stream()
                .map(ProductInfo::getCategoryType)
                .collect(Collectors.toList());

        List<ProductCategory> categoryList = categoryService.findByCategoryTypeIn(categoryTypeList);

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

        return ResultVOUtil.success(productVOList);
    }

    @PostMapping("/listForOrder")
    public List<ProductInfo> listForOrder(@RequestBody List<String> productIdList) {
        return productService.findList(productIdList);
    }

    @PostMapping("/decreaseStock")
    public void decreaseStock(@RequestBody List<CartDTO> cartDTOList) {
        productService.decreaseStock(cartDTOList);
    }
}
```

**要点**：

- **路径映射**：
  - 类级 `@RequestMapping("/product")` + `@GetMapping("/list")` → `GET /product/list`；
  - `@PostMapping("/listForOrder")` → `POST /product/listForOrder`；
  - `@PostMapping("/decreaseStock")` → `POST /product/decreaseStock`。
- **依赖接口**：注入 `ProductService`、`CategoryService`，不直接依赖实现类或 Repository。
- **列表接口**：两次查询（在架商品 + 批量类目）后在内存按 `categoryType` 分组，`BeanUtils.copyProperties` 转 VO，`ResultVOUtil.success()` 包装响应。
- **批量查商品**：`listForOrder` 接收 JSON 字符串数组 `List<String> productIdList`，直接返回 `List<ProductInfo>`（未封装 `ResultVO`）。
- **扣库存**：`decreaseStock` 接收 JSON 数组 `List<CartDTO>`，调用 Service 后返回 `void`（成功 HTTP 200 无响应体）。
- **请求体方式**：`listForOrder`、`decreaseStock` 均为 `POST` + `@RequestBody`，与 order 侧 Feign 的 `@PostMapping` 对应。

**探测接口** `src/main/java/com/imooc/product/controller/ServerController.java:10-17`：

```java
@RestController
public class ServerController {

    @GetMapping("/msg")
    public String msg() {
        return "this is product' msg";
    }
}
```

- 无类级路径前缀，完整路径为 `GET /msg`；返回纯文本 `this is product' msg`，供 order 服务 Feign/RestTemplate 探活。

### 3.2 Service 接口层

**商品服务** `src/main/java/com/imooc/product/service/ProductService.java:11-30`

```java
public interface ProductService {

    /**
     * 查询所有在架商品列表
     */
    List<ProductInfo> findUpAll();

    /**
     * 查询商品列表
     * @param productIdList
     * @return
     */
    List<ProductInfo> findList(List<String> productIdList);

    /**
     * 扣库存
     */
    void decreaseStock(List<CartDTO> cartDTOList);
}
```

**类目服务** `src/main/java/com/imooc/product/service/CategoryService.java:12-15`

```java
public interface CategoryService {

    List<ProductCategory> findByCategoryTypeIn(List<Integer> categoryTypeList);
}
```

**要点**：

- **面向接口**：Controller 只依赖接口，便于替换实现或编写测试替身。
- **返回实体**：Service 接口返回 JPA 实体（`ProductInfo` / `ProductCategory`），由 Controller 决定是否转 VO。
- **业务能力**：已覆盖在架查询、按 ID 批量查询、扣库存三类能力；扣库存以 `void` 表达，失败通过抛出 `ProductException`。

### 3.3 Service 实现层

**商品服务实现** `src/main/java/com/imooc/product/service/impl/ProductServiceImpl.java:20-59`

```java
@Service
public class ProductServiceImpl implements ProductService {

    @Autowired
    private ProductInfoRepository productInfoRepository;

    @Override
    public List<ProductInfo> findUpAll() {
        return productInfoRepository.findByProductStatus(ProductStatusEnum.UP.getCode());
    }

    @Override
    public List<ProductInfo> findList(List<String> productIdList) {
        return productInfoRepository.findByProductIdIn(productIdList);
    }

    @Override
    public void decreaseStock(List<CartDTO> cartDTOList) {
        for (CartDTO cartDTO : cartDTOList) {
            Optional<ProductInfo> productInfoOptional = productInfoRepository.findById(cartDTO.getProductId());
            //判断商品是否存在
            if (!productInfoOptional.isPresent()) {
                throw new ProductException(ResultEnum.PRODUCT_NOT_EXIST);
            }

            ProductInfo productInfo = productInfoOptional.get();
            //库存是否足够
            Integer result = productInfo.getProductStock() - cartDTO.getProductQuantity();
            if (result < 0) {
                throw new ProductException(ResultEnum.PRODUCT_STOCK_ERROR);
            }

            productInfo.setProductStock(result);
            productInfoRepository.save(productInfo);
        }
    }
}
```

**类目服务实现** `src/main/java/com/imooc/product/service/impl/CategoryServiceImpl.java:14-23`

```java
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

**要点**：

- **Bean 注册**：`@Service` 将实现类注册为 Spring Bean，供 Controller 按接口类型注入。
- **状态枚举**：`ProductStatusEnum.UP.getCode()` 返回 `0`，避免魔法数字。
- **批量查询**：`findList` 委托 `findByProductIdIn`，生成 `IN` 条件一次查回。
- **扣库存逻辑**：遍历 `CartDTO`，逐个 `findById` 判断商品是否存在、计算 `stock - quantity` 是否小于 0，通过后 `setProductStock` + `save`；失败抛 `ProductException(ResultEnum.PRODUCT_NOT_EXIST / PRODUCT_STOCK_ERROR)`。
- **无事务/并发控制**：`decreaseStock` 未加 `@Transactional`，先读后写非原子，存在部分扣减与超卖风险。

### 3.4 Repository 层

**商品 Repository** `src/main/java/com/imooc/product/repository/ProductInfoRepository.java:12-17`

```java
public interface ProductInfoRepository extends JpaRepository<ProductInfo, String> {

    List<ProductInfo> findByProductStatus(Integer productStatus);

    List<ProductInfo> findByProductIdIn(List<String> productIdList);
}
```

**类目 Repository** `src/main/java/com/imooc/product/repository/ProductCategoryRepository.java:12-14`

```java
public interface ProductCategoryRepository extends JpaRepository<ProductCategory, Integer> {

    List<ProductCategory> findByCategoryTypeIn(List<Integer> categoryTypeList);
}
```

**要点**：

- **泛型含义**：`JpaRepository<实体类型, 主键类型>`；`ProductInfo` 主键 `String`，`ProductCategory` 主键 `Integer`。
- **方法名派生查询与 SQL**：

```sql
-- findByProductStatus
select ... from product_info where product_status = ?
-- findByProductIdIn
select ... from product_info where product_id in (?, ...)
-- findByCategoryTypeIn
select ... from product_category where category_type in (?, ...)
-- findById / save（JpaRepository 内置）
select ... from product_info where product_id = ?
update product_info set ... where product_id = ?
```

- **代理 Bean**：Repository 接口由 Spring Data JPA 创建代理实现并注册为 Bean。
- **排序缺失**：查询未指定 `ORDER BY`，返回顺序依赖数据库默认行为。

### 3.5 JPA 实体层

**商品实体** `src/main/java/com/imooc/product/dataobject/ProductInfo.java:16-45`

```java
@Data
@Entity
public class ProductInfo {

    @Id
    private String productId;

    private String productName;
    private BigDecimal productPrice;
    private Integer productStock;
    private String productDescription;
    private String productIcon;
    private Integer productStatus;
    private Integer categoryType;
    private Date createTime;
    private Date updateTime;
}
```

**类目实体** `src/main/java/com/imooc/product/dataobject/ProductCategory.java:16-31`

```java
@Data
@Entity
public class ProductCategory {

    @Id
    @GeneratedValue
    private Integer categoryId;

    private String categoryName;
    private Integer categoryType;
    private Date createTime;
    private Date updateTime;
}
```

**要点**：

- **默认表名**：Hibernate 默认命名策略将 `ProductInfo` 映射为 `product_info`，`ProductCategory` 映射为 `product_category`。
- **主键策略**：`ProductInfo.productId` 由业务赋值；`ProductCategory.categoryId` 使用 `@GeneratedValue` 自增。
- **字段映射**：驼峰字段默认转为下划线列名，如 `productStock → product_stock`、`categoryType → category_type`。

字段映射表：

| 实体字段 | 默认列名 | 说明 |
|---|---|---|
| `ProductInfo.productId` | `product_id` | 商品主键 |
| `ProductInfo.productName` | `product_name` | 商品名称 |
| `ProductInfo.productPrice` | `product_price` | 单价 |
| `ProductInfo.productStock` | `product_stock` | 库存（扣库存时更新） |
| `ProductInfo.productDescription` | `product_description` | 描述 |
| `ProductInfo.productIcon` | `product_icon` | 小图 |
| `ProductInfo.productStatus` | `product_status` | `0` 在架，`1` 下架 |
| `ProductInfo.categoryType` | `category_type` | 类目编号 |
| `ProductCategory.categoryId` | `category_id` | 类目主键，自增 |
| `ProductCategory.categoryName` | `category_name` | 类目名称 |
| `ProductCategory.categoryType` | `category_type` | 类目编号 |

### 3.6 DTO、VO 与枚举辅助层

- `CartDTO`（`dto/CartDTO.java:10-28`）：扣库存请求明细，字段 `productId`、`productQuantity`；提供无参构造器（供 Jackson 反序列化）与全参构造器。
- `ResultVO<T>`：统一响应结构，包含 `code`、`msg`、`data`。
- `ResultVOUtil.success(Object)`：构造 `code = 0`、`msg = "成功"`、`data = 入参` 的成功响应。
- `ProductVO`：类目分组，序列化为 `name`、`type`、`foods`。
- `ProductInfoVO`：单个商品，序列化为 `id`、`name`、`price`、`description`、`icon`。
- `ProductStatusEnum`：`UP(0, "在架")`、`DOWN(1, "下架")`。
- `ResultEnum`：`PRODUCT_NOT_EXIST(1, "商品不存在")`、`PRODUCT_STOCK_ERROR(2, "库存有误")`。
- `ProductException`：继承 `RuntimeException`，携带 `code`，支持 `(Integer code, String message)` 与 `(ResultEnum)` 构造器。

VO 通过 `@JsonProperty` 将实体字段名转换为前端约定字段，避免直接暴露库存、状态、时间等内部字段。

## 4. 完整请求数据流

### 4.1 GET /product/list

1. `ProductController.list()` 接收请求。
2. 调用 `productService.findUpAll()` → `productInfoRepository.findByProductStatus(0)`，返回在架商品。
3. Controller 提取商品 `categoryType` 列表，调用 `categoryService.findByCategoryTypeIn(...)` → `productCategoryRepository.findByCategoryTypeIn(...)`。
4. 双层循环匹配 `categoryType`，`BeanUtils.copyProperties` 生成 `ProductInfoVO`，组装 `ProductVO`。
5. `ResultVOUtil.success(productVOList)` 包装为 `ResultVO` 返回 JSON。

响应结构示例：

```json
{
  "code": 0,
  "msg": "成功",
  "data": [
    {
      "name": "热榜",
      "type": 11,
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

### 4.2 POST /product/listForOrder

1. order 服务 `ProductClient.listForOrder(List<String>)` 经 Feign POST `/product/listForOrder` 发送 JSON 数组。
2. `ProductController.listForOrder(@RequestBody List<String>)` 接收商品 ID 列表。
3. `ProductServiceImpl.findList` → `ProductInfoRepository.findByProductIdIn` 执行 `where product_id in (...)`。
4. 返回 `List<ProductInfo>` JSON 数组（不封装 `ResultVO`）。

### 4.3 POST /product/decreaseStock

1. order 服务 `ProductClient.decreaseStock(List<CartDTO>)` 经 Feign POST `/product/decreaseStock` 发送 JSON 数组。
2. `ProductController.decreaseStock(@RequestBody List<CartDTO>)` 接收明细列表。
3. `ProductServiceImpl.decreaseStock` 循环处理每个 `CartDTO`：
   - `findById` 判断商品是否存在，不存在抛 `ProductException(PRODUCT_NOT_EXIST)`；
   - `stock - quantity < 0` 抛 `ProductException(PRODUCT_STOCK_ERROR)`；
   - 校验通过 `setProductStock(result)` 并 `save(productInfo)`。
4. 成功返回 HTTP 200 无响应体；失败返回 500 默认错误响应。

### 4.4 GET /msg

`ServerController.msg()` 直接返回字符串 `this is product' msg`，`StringHttpMessageConverter` 以 `text/plain` 写出，不访问数据库与其他 Bean。

## 5. 设计要点总结

| 要点 | 说明 |
|---|---|
| 分层清晰 | Controller、Service、Repository、Entity 职责分离 |
| 面向接口 | Controller 依赖 Service 接口，便于替换实现和测试 |
| 派生查询 | Repository 通过方法名生成 SQL，减少样板代码 |
| 批量操作 | 类目与商品均使用 `IN` 一次查询，避免 N+1 |
| 枚举常量 | `ProductStatusEnum`、`ResultEnum` 替代魔法数字 |
| 统一响应 | 列表接口使用 `ResultVOUtil.success()` 返回 `ResultVO`；订单相关接口直接返回实体/void |
| 跨服务接口 | 提供 `listForOrder`、`decreaseStock` 供 order 服务 Feign 调用 |
| 业务异常 | 扣库存校验失败抛 `ProductException`，携带错误码与消息 |
| 配置外置 | 数据源、Eureka、端口配置在 `application.yml` |

## 6. 已知问题 / 风险

- **泛型签名不一致**：`list()` 声明返回 `ResultVO<ProductVO>`，但 `data` 实际是 `List<ProductVO>`，存在原始类型告警。
- **空集合未防御**：在架商品为空时仍调用 `findByCategoryTypeIn(空列表)`；`listForOrder` 传入空列表也未校验。
- **空指针风险**：`productInfo.getCategoryType().equals(...)` 在 `categoryType` 为 `null` 时可能抛 NPE；`decreaseStock` 中 `productQuantity` 为 `null` 时自动拆箱抛 NPE。
- **重复类目编号**：`categoryTypeList` 未去重，同一类目有多个商品时会重复传参。
- **O(C×P) 分组**：类目与商品双层循环，数据量大时性能下降。
- **隐式属性拷贝**：`BeanUtils.copyProperties` 依赖字段同名，字段改名会静默丢值。
- **数据一致性**：两表 `category_type` 没有外键约束，数据不一致时列表接口返回空数组。
- **扣库存无事务**：`decreaseStock` 无 `@Transactional`，循环中后续明细校验失败时前面已 `save` 的库存不会回滚。
- **扣库存并发超卖**：先 `findById` 后 `save` 非原子，并发请求可能覆盖库存。
- **扣库存入参未校验**：未校验 `productQuantity > 0`、商品是否在架，负数数量会反向增加库存。
- **异常未统一处理**：`ProductException` 未被全局异常处理器捕获，接口返回默认 500 而非统一 `ResultVO`；`ProductException.code` 无 getter。
- **订单接口响应风格不统一**：`listForOrder` 返回裸实体、`decreaseStock` 返回 `void`，与 `/product/list` 的 `ResultVO` 风格不一致。
- **字段注入**：`@Autowired` 字段注入不利于构造期校验和单元测试。
- **包名大写**：`com.imooc.product.VO` 不符合 Java 包名小写规范。
- **无分页**：一次性返回全部在架商品和类目，数据量增长后响应不可控。
- **敏感配置明文**：数据库账号密码、Eureka 地址直接写在 `application.yml`。
- **默认表名依赖**：实体未显式声明 `@Table`，依赖 Hibernate 默认命名策略。
- **测试依赖真实环境**：`@SpringBootTest` 连接真实 MySQL 与 Eureka；`decreaseStock` 测试会真实扣减库存。

## 7. 建议改进方向

- 将 `list()` 返回类型改为 `ResultVO<List<ProductVO>>`，并使用 `new ResultVO<>()` 消除原始类型。
- 对 `categoryTypeList` 使用 `.distinct()` 去重，空列表直接返回空结果；`listForOrder` 对空列表判空返回空集合。
- 使用 `Objects.equals(...)` 规避 NPE，并在 `decreaseStock` 校验 `productQuantity > 0`、商品在架状态。
- 用 `Map<Integer, List<ProductInfo>>` 预分组，将分组复杂度降为 O(C+P)。
- 为 `decreaseStock` 增加 `@Transactional(rollbackFor = Exception.class)`，改用原子条件更新或乐观锁防超卖。
- 增加 `@RestControllerAdvice` 将 `ProductException` 转为统一 `ResultVO` 错误响应，并为 `ProductException` 补充 `getCode()`。
- 统一订单相关接口响应风格：封装 `ResultVO` 或专用 DTO，避免直接返回实体。
- 用显式转换方法或 MapStruct 替代 `BeanUtils.copyProperties`。
- 将字段注入改为构造器注入，并使用 `private final`。
- 将 `VO` 包名改为小写 `vo`。
- 为列表接口增加分页参数。
- 将数据库账号密码与 Eureka 地址改为环境变量占位符。
- 为实体补充 `@Table(name = "...")`，显式声明表名。
- 使用 `@DataJpaTest` + H2 或 Mock Repository 编写隔离测试；扣库存测试使用 `@Transactional` 回滚或断言后恢复数据。
- 移除调试用的 `BasicBinder: trace` 日志配置，按环境控制 SQL 日志。

## 8. 测试与验证

相关测试：

| 测试类 | 验证内容 |
|---|---|
| `ProductServiceTest` | `findUpAll()`、`findList(Arrays.asList(...))` 返回非空列表；`decreaseStock` 扣减指定商品库存 |
| `ProductInfoRepositoryTest` | `findByProductStatus(0)` 返回非空列表 |
| `ProductCategoryRepositoryTest` | `findByCategoryTypeIn(Arrays.asList(11, 12))` 返回非空列表 |
| `ProductApplicationTests` | Spring 上下文可加载 |
| `ProductServiceImplTest` | 当前为空测试，未验证逻辑 |

运行前提：

- MySQL 已启动，`SpringCloud_Sell` 数据库与两张表存在。
- `product_info` 至少有一条 `product_status = 0` 的数据，且存在测试商品 `157875196366160022` 且库存不少于 2（`decreaseStock` 测试会真实修改库存）。
- 两张表的 `category_type` 能对应。
- 测试上下文会连接 Eureka，建议先启动 `eurkea`。

常用命令：

```bash
mvn compile
mvn test -Dtest=ProductServiceTest
mvn test -Dtest=ProductInfoRepositoryTest
mvn test -Dtest=ProductCategoryRepositoryTest
```

启动后验证：

```bash
curl http://localhost:8080/product/list
curl http://localhost:8080/msg
curl -X POST http://localhost:8080/product/listForOrder \
  -H "Content-Type: application/json" \
  -d '["157875196366160022"]'
```

## 9. 相关文档

- [ProductController.list 函数分析](ProductController_list分析.md)
- [ProductController.listForOrder 函数分析](ProductController_listForOrder分析.md)
- [ProductController.decreaseStock 函数分析](ProductController_decreaseStock分析.md)
- [ServerController.msg 函数分析](ServerController_msg分析.md)
- [product 商品服务 API 文档](../docs/product-api.md)
- [商品服务层说明](../docs/guide/product-service-layer.md)
- [类目服务层说明](../docs/guide/category-service.md)
- [商品列表接口说明](../docs/guide/product-controller-list.md)
- [VO 说明](../docs/guide/product-vo.md)
