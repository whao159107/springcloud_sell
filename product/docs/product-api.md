# product 商品服务 API 文档（含 Postman 调用示例）

> 服务名：`product`，默认端口：`8080`
> 配套 Postman 集合：[product-api.postman_collection.json](postman/product-api.postman_collection.json)
> 下单接口文档：[order 下单流程 API 文档](../../order/docs/order-api.md)

---

## 1. 环境与前置条件

| 服务 | 应用名 | 地址 | 说明 |
|---|---|---|---|
| Eureka | — | `http://localhost:8761/eureka/` | 先启动 |
| product | `product` | `http://localhost:8080` | 本文档接口所在服务 |

- 本地 MySQL 已启动，数据库 `SpringCloud_Sell` 存在 `product_info`、`product_category` 表；
- `product_info` 中有测试数据（如 `157875196366160022`、`164103465734242707`）且库存充足；
- product 服务已注册到 Eureka；
- 当前无全局异常处理器，`ProductException` 抛出后返回 Spring Boot 默认 500 错误响应。

## 2. Postman 快速导入

1. 打开 Postman → 左上角 **Import** → 选择 `product/docs/postman/product-api.postman_collection.json`；
2. 集合内已定义变量 `product_base = http://localhost:8080`；
3. 选择对应请求 → 点击 **Send** 即可调用；
4. 如需手动创建请求，按下面各接口的「Postman 设置」逐项配置。

---

## 3. product 服务接口

### 3.1 查询商品列表（在架商品，按类目分组）

| 项目 | 内容 |
|---|---|
| Method / URL | `GET http://localhost:8080/product/list` |
| 参数 | 无 |
| 返回 | `ResultVO<List<ProductVO>>` |

**Postman**：Method `GET`，URL 填 `http://localhost:8080/product/list`，无 Body，Send。

响应示例：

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
          "price": 0.01,
          "description": "粥",
          "icon": "http://..."
        }
      ]
    }
  ]
}
```

### 3.2 按商品 ID 批量查询（Feign 调用接口）

| 项目 | 内容 |
|---|---|
| Method / URL | `POST http://localhost:8080/product/listForOrder` |
| Content-Type | `application/json` |
| 请求体 | JSON 字符串数组，如 `["157875196366160022","164103465734242707"]` |
| 返回 | `List<ProductInfo>` JSON 数组（直接返回实体，不封装 `ResultVO`） |

**Postman 设置**：

1. Method 选择 `POST`，URL 填 `http://localhost:8080/product/listForOrder`；
2. **Body** → 选择 **raw** → 右侧类型选择 **JSON**；
3. 输入：

```json
["157875196366160022","164103465734242707"]
```

4. Headers 保持默认（自动 `Content-Type: application/json`），点击 **Send**。

返回示例：

```json
[
  {
    "productId": "157875196366160022",
    "productName": "皮蛋粥",
    "productPrice": 0.01,
    "productStock": 37,
    "productDescription": "好吃的皮蛋粥",
    "productIcon": "http://...",
    "productStatus": 0,
    "categoryType": 11,
    "createTime": "2017-03-28T11:19:39.000+0000",
    "updateTime": "2017-03-28T11:19:39.000+0000"
  }
]
```

### 3.3 扣库存（Feign 调用接口）

| 项目 | 内容 |
|---|---|
| Method / URL | `POST http://localhost:8080/product/decreaseStock` |
| Content-Type | `application/json` |
| 请求体 | JSON 数组，元素为 `CartDTO`：`productId`、`productQuantity` |
| 返回 | 成功时 HTTP 200，无响应体（`void`） |

**Postman 设置**：

1. Method 选择 `POST`，URL 填 `http://localhost:8080/product/decreaseStock`；
2. **Body** → 选择 **raw** → **JSON**；
3. 输入：

```json
[{"productId":"157875196366160022","productQuantity":2}]
```

4. 点击 **Send**，成功时 Status 显示 `200 OK`，Body 为空。

错误情况：商品不存在或库存不足时 product 抛 `ProductException`，Postman 收到 HTTP 500 默认错误响应。

### 3.4 探测接口

| 项目 | 内容 |
|---|---|
| Method / URL | `GET http://localhost:8080/msg` |
| 返回 | 纯文本 `this is product' msg` |

**Postman**：GET 请求直接 Send，Body 为纯文本。
