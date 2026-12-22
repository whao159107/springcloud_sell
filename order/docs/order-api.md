# 下单流程 API 文档（含 Postman 调用示例）

> 适用范围：order 服务下单及商品查询/扣库存相关接口
> 配套 Postman 集合：[order-api.postman_collection.json](postman/order-api.postman_collection.json)

---

## 1. 环境与前置条件

| 服务 | 应用名 | 地址 | 说明 |
|---|---|---|---|
| Eureka | — | `http://localhost:8761/eureka/` | 先启动 |
| product | `product` | `http://localhost:8080` | 商品查询 / 扣库存 |
| order | `order` | `http://localhost:8082` | 下单入口 |

- 本地 MySQL 已启动，数据库 `SpringCloud_Sell` 存在 `product_info`、`order_master`、`order_detail` 表；
- `product_info` 中有测试数据（如 `157875196366160022`、`164103465734242707`）且库存充足；
- `order`、`product` 均注册到 Eureka；
- 当前项目无全局异常处理器，业务异常（商品不存在、库存不足、参数错误等）会以 Spring Boot 默认 500 错误响应返回。

## 2. Postman 快速导入

1. 打开 Postman → 左上角 **Import** → 选择 `order/docs/postman/order-api.postman_collection.json`；
2. 集合内已定义变量 `order_base = http://localhost:8082`（order 服务接口集合）；
   - product 服务接口请导入 `product/docs/postman/product-api.postman_collection.json`（变量 `product_base = http://localhost:8080`）
3. 选择对应请求（如「下单 - POST /order/create (x-www-form-urlencoded)」）→ 点击 **Send** 即可调用；
4. 如需手动创建请求，按下面各接口的「Postman 设置」逐项配置。

---

## 3. 创建订单

### 3.1 基本信息

| 项目 | 内容 |
|---|---|
| 名称 | 创建订单 |
| Method | `POST` |
| URL | `http://localhost:8082/order/create` |
| Content-Type | `application/x-www-form-urlencoded`（也可用 `multipart/form-data`） |
| 返回 | `application/json`，`ResultVO<Map<String, String>>` |

### 3.2 请求参数（表单字段）

| 字段 | 类型 | 必填 | 说明 | 示例 |
|---|---|---|---|---|
| `name` | String | 是 | 买家姓名 | `张三` |
| `phone` | String | 是 | 买家手机号 | `18868822111` |
| `address` | String | 是 | 收货地址 | `慕课网总部` |
| `openid` | String | 是 | 买家微信 openid | `ew3euwhd7sjw9diwkq` |
| `items` | String | 是 | 购物车明细的 **JSON 数组字符串**，元素字段为 `productId`、`productQuantity` | 见下方 |

`items` 示例（单行 JSON，作为字符串放入表单字段）：

```json
[{"productId":"157875196366160022","productQuantity":2},{"productId":"164103465734242707","productQuantity":1}]
```

> 说明：当前后端只读取 `productId` 与 `productQuantity`；后续商品名、单价、小图由 order 服务调用 product 服务查询后自动回填，无需前端传入。

### 3.3 Postman 手动配置（视频演示方式）

**方式 A：x-www-form-urlencoded（推荐，视频中常用）**

1. 新建请求，Method 选择 `POST`，地址栏填 `http://localhost:8082/order/create`；
2. 点击 **Body** 标签 → 选择 **x-www-form-urlencoded**；
3. 在 Key/Value 表格中逐行填写：

| Key | Value |
|---|---|
| `name` | `张三` |
| `phone` | `18868822111` |
| `address` | `慕课网总部` |
| `openid` | `ew3euwhd7sjw9diwkq` |
| `items` | `[{"productId":"157875196366160022","productQuantity":2},{"productId":"164103465734242707","productQuantity":1}]` |

4. **Headers** 保持默认（Postman 会自动生成 `Content-Type: application/x-www-form-urlencoded`）；
5. 点击 **Send**，下方返回 200 及响应 JSON。

**方式 B：form-data**

1. Body 选择 **form-data**；
2. 按上表填写 5 个 Key，所有 Value 类型保持 **Text**（`items` 不要选 File）；
3. 点击 **Send**。

### 3.4 成功响应示例

```json
{
  "code": 0,
  "msg": "成功",
  "data": {
    "orderId": "152946237769248150"
  }
}
```

- `code = 0` 表示成功，`msg = "成功"`；
- `data.orderId` 为本次订单号（`KeyUtil` 生成的时间戳 + 随机数）；
- 同时 `order_detail` 写入各商品明细、`order_master` 写入订单主表、product 服务 `product_info.product_stock` 扣减对应库存。

### 3.5 等价 curl

```bash
curl -X POST http://localhost:8082/order/create \
  --data-urlencode "name=张三" \
  --data-urlencode "phone=18868822111" \
  --data-urlencode "address=慕课网总部" \
  --data-urlencode "openid=ew3euwhd7sjw9diwkq" \
  --data-urlencode 'items=[{"productId":"157875196366160022","productQuantity":2},{"productId":"164103465734242707","productQuantity":1}]'
```

### 3.6 常见错误

| 场景 | 现象 | 原因 |
|---|---|---|
| 缺少 `name`/`phone`/`address`/`openid`/`items` 任一字段 | HTTP 500，提示必填校验信息 | `OrderForm` 上 `@NotEmpty` 校验失败抛 `OrderException(PARAM_ERROR)` |
| `items` 不是合法 JSON | HTTP 500，日志 `【json转换】错误` | `OrderForm2OrderDTOConverter` 解析失败抛 `PARAM_ERROR` |
| `items` 为 `[]` | HTTP 500 | 购物车明细为空抛 `OrderException(CART_EMPTY)` |
| `productId` 不存在或库存不足 | HTTP 500 | product 侧 `ProductException`（商品不存在 / 库存有误）导致 Feign 调用失败 |
| 提示 `PRODUCT` 无可用实例 / 连接失败 | HTTP 500 | product 未启动、未注册到 Eureka 或 Eureka 地址不一致 |

---

## 4. product 服务接口

product 服务的商品列表查询、批量查商品、扣库存、探测接口已拆分至：

- 文档：[product/docs/product-api.md](../../product/docs/product-api.md)
- Postman 集合：[product/docs/postman/product-api.postman_collection.json](../../product/docs/postman/product-api.postman_collection.json)

## 5. order 服务联调测试接口

以下接口位于 order 服务（端口 `8082`），用于验证 RestTemplate / Feign 跨服务调用，均为 `GET`、无参数，在 Postman 中直接填写 URL 后 Send 即可：

| 接口 | URL | 说明 | 成功响应 |
|---|---|---|---|
| `GET /getProductMsg` | `http://localhost:8082/getProductMsg` | 通过 Feign `ProductClient.productMsg()` 调 product `/msg` | `this is product' msg` |
| `GET /getProductList` | `http://localhost:8082/getProductList` | 通过 Feign 查询商品 `164103465734242707` 并打印日志 | `ok` |
| `GET /productDecreaseStock` | `http://localhost:8082/productDecreaseStock` | 通过 Feign 对商品 `164103465734242707` 扣减 2 件并打印日志 | `ok` |

> 注意：`/productDecreaseStock` 每次调用都会真实扣减库存，重复调用会持续减少 `product_stock`。

---

## 6. 推荐 Postman 联调顺序

1. `GET http://localhost:8080/msg` → 确认 product 服务已启动；
2. `GET http://localhost:8080/product/list` → 确认数据库有测试商品；
3. `GET http://localhost:8082/getProductMsg` → 确认 order 能通过 Eureka/Feign 调到 product；
4. `POST http://localhost:8082/order/create`（x-www-form-urlencoded 填写 5 个字段）→ 下单成功返回 `orderId`；
5. 在 MySQL 中检查 `order_master`、`order_detail` 新增记录，`product_info.product_stock` 减少对应数量。

## 7. 返回码约定

| code | msg | 说明 |
|---|---|---|
| 0 | 成功 | 请求处理成功 |
| — | — | 当前业务异常（`OrderException`、`ProductException`、`FeignException`）未被全局异常处理捕获，表现为 HTTP 500 默认错误响应，后续可接入 `@RestControllerAdvice` 统一为 `ResultVO` 错误码 |
