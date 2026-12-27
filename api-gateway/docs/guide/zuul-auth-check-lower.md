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

## 3. 测试

```bash
# 买家场景：无 Cookie 401；带买家 Cookie 放行
curl -i -X POST "http://localhost:9000/order/create"
curl -i -b cookies-buyer.txt -X POST "http://localhost:9000/order/create"

# 卖家场景：无 token 401；带卖家 Cookie（token 在 Redis 中有效）放行
curl -i -b cookies-buyer.txt -X POST "http://localhost:9000/order/finish?orderId=<orderId>"   # 买家 token 也在 Redis，但会通过（仅校验 token 有值）
curl -i -b cookies-seller.txt -X POST "http://localhost:9000/order/finish?orderId=<orderId>"

# 商品列表两个过滤器都不拦截，可直接访问
curl -i "http://localhost:9000/myProduct/product/list"
```

完整流程：启动 eurkea → config → product → order → user → api-gateway，依次调用：
1. `GET http://localhost:8083/login/buyer?openid=abc` 获取买家 Cookie；
2. 带买家 Cookie 调 `POST http://localhost:9000/order/create` 下单；
3. `GET http://localhost:8083/login/seller?openid=xyz` 获取卖家 Cookie（token 写入 Redis）；
4. 带卖家 Cookie 调 `POST http://localhost:9000/order/finish?orderId=<orderId>` 完结订单。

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
