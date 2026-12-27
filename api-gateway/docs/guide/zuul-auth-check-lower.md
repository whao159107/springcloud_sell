# 完成权限校验（下）

> 分支：`zuul_9.8`
> 对应课程：第 9 章 Zuul 综合使用 · 9-8 完成权限校验（下）
> 相关文档：[AuthFilter 权限校验（下）分析](../doc/AuthFilter_lower分析.md) | [完成权限校验（上）](zuul-auth-check-upper.md)

## 1. 本节目标

把 9-7 中集中在一个 `AuthFilter` 里的校验按角色拆分为两个过滤器，并用 `shouldFilter` 等价逻辑只对目标接口生效：

| 过滤器 | 作用路径 | 校验规则 |
|---|---|---|
| `AuthBuyerFilter` | `/order/create` | Cookie 中存在非空 `openid` |
| `AuthSellerFilter` | `/order/finish` | Cookie 中存在非空 `token`，且 Redis 中 `token_{token}` 的值非空 |

其他接口（如 `/product/list`）两个过滤器都不校验，直接放行。

## 2. 实现

### 2.1 AuthBuyerFilter

```java
@Component
public class AuthBuyerFilter implements GlobalFilter, Ordered {
    private static final String ORDER_CREATE_URI = "/order/create";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 等价于 Zuul 的 shouldFilter()：仅 /order/create 需要买家校验
        if (!ORDER_CREATE_URI.equals(exchange.getRequest().getURI().getPath())) {
            return chain.filter(exchange);
        }
        String openid = CookieUtil.get(exchange, CookieConstant.OPENID);
        if (!StringUtils.hasText(openid)) {
            return unauthorized(exchange);
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 10; }
}
```

### 2.2 AuthSellerFilter

```java
@Component
public class AuthSellerFilter implements GlobalFilter, Ordered {
    private static final String ORDER_FINISH_URI = "/order/finish";

    private final ReactiveStringRedisTemplate redisTemplate;

    public AuthSellerFilter(ReactiveStringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 等价于 Zuul 的 shouldFilter()：仅 /order/finish 需要卖家校验
        if (!ORDER_FINISH_URI.equals(exchange.getRequest().getURI().getPath())) {
            return chain.filter(exchange);
        }
        String token = CookieUtil.get(exchange, CookieConstant.TOKEN);
        if (!StringUtils.hasText(token)) {
            return unauthorized(exchange);
        }
        return redisTemplate.opsForValue()
                .get(String.format(RedisConstant.TOKEN_TEMPLATE, token))
                .defaultIfEmpty("")
                .flatMap(value -> StringUtils.hasText(value) ? chain.filter(exchange) : unauthorized(exchange));
    }

    @Override
    public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 11; }
}
```

> 课程中通过 Zuul 的 `shouldFilter()` 判断请求 URI 是否为目标接口（是才执行 `run()`）。
> Gateway 的 `GlobalFilter` 没有 `shouldFilter()`，这里在 `filter()` 开头做等价判断：不是目标路径直接 `chain.filter(exchange)` 放行。
> 原来的 `AuthFilter` 已删除，统一由这两个过滤器承担鉴权。

## 3. 测试（带 Cookie 访问示例）

前置：eurkea(8761) → config(8081) → product(8080) → order(8082) → user(8083) → api-gateway(9000) 均已启动；
`user_info` 表中存在 `openid=abc` 的买家（role=1）与 `openid=xyz` 的卖家（role=2）；Redis 正常。
注意：api-gateway 必须用当前 `zuul_9.8` 分支的代码重新编译并重启（9-1 的 `TokenFilter` 已删除，旧进程会要求 `?token=` 导致带 Cookie 也 401）。

### 3.1 买家登录并带 Cookie 下单（curl）

```bash
# 1. 买家登录：user 服务写 Cookie（openid=abc、token=<UUID>）
curl -i -c cookies-buyer.txt "http://localhost:8083/login/buyer?openid=abc"

# 2. 不带 Cookie 经网关下单：AuthBuyerFilter 拦截 → 401 Unauthorized
curl -i -X POST "http://localhost:9000/order/create"

# 3. 带买家 Cookie 经网关下单：校验通过并转发到 order 服务 → 返回 orderId
curl -i -b cookies-buyer.txt -X POST "http://localhost:9000/order/create" \
  -d "name=zhangsan" \
  -d "phone=18868822111" \
  -d "address=muke" \
  -d "openid=abc" \
  --data-urlencode 'items=[{"productId":"157875196366160022","productQuantity":2},{"productId":"164103465734242707","productQuantity":1}]'
```

### 3.2 卖家登录并带 Cookie 完结订单（curl）

```bash
# 1. 卖家登录：写 Cookie（openid=xyz、token=<UUID>），Redis 写入 token_<UUID>=xyz
curl -i -c cookies-seller.txt "http://localhost:8083/login/seller?openid=xyz"

# 2. 带卖家 Cookie 经网关完结订单：AuthSellerFilter 校验 token + Redis 通过后转发
curl -i -b cookies-seller.txt -X POST "http://localhost:9000/order/finish?orderId=<orderId>"

# 3. 伪造 token Cookie：Redis 中查不到 token_fake → 401 Unauthorized
curl -i -X POST "http://localhost:9000/order/finish?orderId=<orderId>" -H "Cookie: token=fake"
```

### 3.3 使用 Apifox 调试

**买家下单（Headers 手动携带 Cookie）**

1. 新建请求：Method `POST`，URL `http://localhost:9000/order/create`；
2. Body 选择 `form-data`（或 `x-www-form-urlencoded`），填写 5 个字段：

   | 参数名 | 参数值 |
   |---|---|
   | name | 张三 |
   | phone | 18868822111 |
   | address | 慕课网总部 |
   | openid | ew3euwhd7sjw9diwkq |
   | items | `[{"productId":"157875196366160022","productQuantity":2},{"productId":"164103465734242707","productQuantity":1}]` |

3. 在 **Headers** 标签手动添加 Header（也可在 Cookies 标签添加同名 Cookie）：

   | 参数名 | 参数值 |
   |---|---|
   | Cookie | openid=abc |

4. 点击「发送」：
   - 带 `Cookie: openid=abc` → `200`，返回 `{"code":0,"msg":"成功","data":{"orderId":"..."}}`；
   - 取消/删除该 Cookie 再发送 → `401 Unauthorized`。

**卖家完结订单**

1. 新建请求 `GET http://localhost:8083/login/seller`，Params 添加 `openid=xyz`，发送；
2. 从响应头 `Set-Cookie: token=<UUID>` 中复制 token 值（或从 Apifox 右下角「Cookie 管理」查看）；
3. 新建请求 `POST http://localhost:9000/order/finish`，Params 添加 `orderId=<订单ID>`；
4. Headers 添加 `Cookie: token=<UUID>`（或 Cookies 标签添加 `token`）；
5. 发送 → `200` 返回订单数据；把 token 改成 `fake` 再发送 → `401 Unauthorized`（Redis 中无 `token_fake`）。

**注意事项**

- `Content-Type` 要与 Body 类型一致：Body 用 `form-data` / `x-www-form-urlencoded` 时由 Apifox 自动生成表单类型，不要手动改成 `application/json`，否则 `OrderController.create(@Valid OrderForm orderForm)` 无法绑定表单参数；
- Cookie 放在 **Headers**（`Cookie: openid=abc`）或 **Cookies** 标签效果相同；Headers 方式更直观，Cookies 标签便于统一管理；
- 直连 `http://localhost:8082/order/create` 不经过网关，不鉴权；验证鉴权必须请求网关 `9000`；
- 买家鉴权只校验 Cookie `openid` 非空（随便写也能通过）；卖家鉴权必须使用 `/login/seller` 写入 Redis 的真实 token；
- **卖家登录前先清理 Apifox 全局 Cookie**：若请求自动带上了之前的 `token` Cookie，`LoginController.seller` 开头的“已登录判断”（只判断 Cookie `token` 是否存在，未校验 Redis/角色）会直接返回成功，不会生成新的卖家 token、`openid` 也仍显示旧的 `abc`。在 Cookie 管理里删除 `localhost` 的 Cookie 或关闭「启用全局 Cookie」后再调 `/login/seller?openid=xyz`，即可得到新的 `openid=xyz` 和 `token=<新UUID>`。

### 3.4 其他验证

```bash
# 商品列表两个过滤器都不拦截，可直接访问
curl -i "http://localhost:9000/myProduct/product/list"
```

## 4. 小结（视频末尾总结）

- **Zuul 权限校验**：在前置过滤器（Pre）中实现，可利用 `shouldFilter()` 只对目标接口生效；
- **分布式 Session vs OAuth2**：

| 方案 | 说明 | 优点 | 缺点 |
|---|---|---|---|
| 分布式 Session | 登录态存 Redis 等共享存储，Cookie 携带 Session ID | 实现直观，Spring Session 支持 | 跨域/多端适配繁琐，扩展与治理成本高 |
| OAuth2 / Token | 授权服务器颁发 Token（JWT 等），资源服务校验 Token | 标准化、无状态、适合多端开放 API | 实现与密钥/刷新机制复杂 |

本项目（模拟登录）采用“Cookie openid/token + Redis 映射”的简化方式，属于分布式 Session 思路的教学演示。

## 5. 课程 Zuul 与本项目 Gateway 对照

| 能力 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 按接口过滤 | `shouldFilter()` 返回 false 不执行 run | `filter()` 开头判断路径，不匹配直接 `chain.filter` 放行 |
| 拆分过滤器 | `AuthBuyerFilter`、`AuthSellerFilter` 继承 `ZuulFilter` | 同样的两个类实现 `GlobalFilter` |
| 顺序 | `PRE_DECORATION_FILTER_ORDER - 1` | `HIGHEST_PRECEDENCE + 10`（买家）、`+11`（卖家） |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `api-gateway/src/main/java/com/imooc/apigateway/filter/AuthBuyerFilter.java` | 买家鉴权过滤器 |
| `api-gateway/src/main/java/com/imooc/apigateway/filter/AuthSellerFilter.java` | 卖家鉴权过滤器 |
| （删除）`api-gateway/src/main/java/com/imooc/apigateway/filter/AuthFilter.java` | 拆分前集中式鉴权过滤器 |
