# 完成权限校验（上）

> 分支：`zuul_9.7`
> 对应课程：第 9 章 Zuul 综合使用 · 9-7 完成权限校验（上）
> 相关文档：[AuthFilter 权限校验（上）分析](../doc/AuthFilter_upper分析.md) | [模拟买家卖家登录功能实现（下）](../../../user/docs/guide/buyer-seller-login-lower.md)

## 1. 背景

9-4/9-5 的登录接口已在用户浏览器写入 Cookie：

- `openid=...`：买家/卖家 openid；
- `token=UUID`：登录 token，同时在 Redis 中保存 `token_{UUID} = openid`（TTL 7200 秒）。

9-3 的 `AuthFilter` 还是只放行的骨架，本节在网关中结合 Cookie 与 Redis 完成接口权限校验：

| 接口 | 校验规则 | 失败处理 |
|---|---|---|
| `/order/create` | Cookie 中有非空 `openid`（买家登录后写入） | 401 |
| `/order/finish` | Cookie 中有非空 `token`，且 Redis 中 `token_{token}` 的值非空 | 401 |
| `/product/list` 等其他接口 | 直接放行 | - |

## 2. 网关接入 Redis

1. `api-gateway/pom.xml` 增加 `spring-boot-starter-data-redis`；
2. 配置 Redis 连接（`api-gateway/src/main/resources/bootstrap.yml` 与 `config-repo/api-gateway-dev.yml`）：

```yaml
spring:
  redis:
    host: localhost
    port: 6379
    password: 123456
```

## 3. AuthFilter 实现

课程中基于 Zuul + Servlet：`HttpServletRequest` 读取 Cookie，`StringRedisTemplate` 同步查询 Redis。本项目基于 WebFlux，适配为：

- 使用 `ServerWebExchange` 读取 Cookie（`CookieUtil.get(exchange, name)`）；
- 使用 `ReactiveStringRedisTemplate` 非阻塞查询 Redis；
- 常量放在 `com.imooc.apigateway.constant`，与 user 服务保持一致的 Cookie 名/key 模板。

```java
@Component
public class AuthFilter implements GlobalFilter, Ordered {

    private final ReactiveStringRedisTemplate redisTemplate;

    public AuthFilter(ReactiveStringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String uri = exchange.getRequest().getURI().getPath();

        // /order/create 只能买家访问（cookie 里有 openid）
        if ("/order/create".equals(uri)) {
            String openid = CookieUtil.get(exchange, CookieConstant.OPENID);
            if (!StringUtils.hasText(openid)) {
                return unauthorized(exchange);
            }
        }

        // /order/finish 只能卖家访问（cookie 里有 token，并且对应的 redis 中有值）
        if ("/order/finish".equals(uri)) {
            String token = CookieUtil.get(exchange, CookieConstant.TOKEN);
            if (!StringUtils.hasText(token)) {
                return unauthorized(exchange);
            }
            return redisTemplate.opsForValue()
                    .get(String.format(RedisConstant.TOKEN_TEMPLATE, token))
                    .defaultIfEmpty("")
                    .flatMap(value -> StringUtils.hasText(value) ? chain.filter(exchange) : unauthorized(exchange));
        }

        // /product/list 都可访问，其他请求直接放行
        return chain.filter(exchange);
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 10; }
}
```

> 路径差异：课程中 order 服务带 context-path，网关路径为 `/order/order/create`、`/order/order/finish`；
> 本项目 order 服务 Controller 映射为 `/order/create`、`/order/finish`，因此过滤器按本项目路径判断。

## 4. 测试

前置：Eureka、Config、product、order、user、api-gateway 已启动，RabbitMQ/Redis/MySQL 正常；`config-repo/api-gateway-dev.yml` 已同步到配置中心远程仓库。

```bash
# 1. 未登录访问下单接口：401
curl -i -X POST "http://localhost:9000/order/create"

# 2. 买家登录拿到 Cookie，再经网关下单接口：通过鉴权（后续交给 order 服务处理参数）
curl -i -c cookies-buyer.txt "http://localhost:8083/login/buyer?openid=abc"
curl -i -b cookies-buyer.txt -X POST "http://localhost:9000/order/create"

# 3. 卖家登录拿到 token Cookie，再访问完结订单接口：通过鉴权
curl -i -c cookies-seller.txt "http://localhost:8083/login/seller?openid=xyz"
curl -i -b cookies-seller.txt -X POST "http://localhost:9000/order/finish?orderId=<orderId>"

# 4. 伪造 token Cookie：Redis 中无对应 key，返回 401
curl -i -H "Cookie: token=fake-token" -X POST "http://localhost:9000/order/finish?orderId=<orderId>"

# 5. 商品列表无需登录：直接可访问
curl -i "http://localhost:9000/myProduct/product/list"
```

## 5. 课程 Zuul 与本项目 Gateway 对照

| 能力 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 读取 Cookie | `CookieUtil.get(HttpServletRequest, name)` | `CookieUtil.get(ServerWebExchange, name)`（Reactive） |
| 查 Redis | `StringRedisTemplate.opsForValue().get(...)`（阻塞） | `ReactiveStringRedisTemplate.opsForValue().get(...)`（非阻塞 Mono） |
| 拦截响应 | `setSendZuulResponse(false)` + 401 | `response.setStatusCode(401)` + `setComplete()` |
| 路径判断 | `/order/order/create`、`/order/order/finish` | `/order/create`、`/order/finish` |

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `api-gateway/pom.xml` | 增加 `spring-boot-starter-data-redis` |
| `api-gateway/src/main/resources/bootstrap.yml`、`config-repo/api-gateway-dev.yml` | 增加 Redis 连接配置 |
| `api-gateway/src/main/java/com/imooc/apigateway/constant/CookieConstant.java` | Cookie 常量 |
| `api-gateway/src/main/java/com/imooc/apigateway/constant/RedisConstant.java` | Redis key 模板 |
| `api-gateway/src/main/java/com/imooc/apigateway/util/CookieUtil.java` | Reactive 版 Cookie 读取工具 |
| `api-gateway/src/main/java/com/imooc/apigateway/filter/AuthFilter.java` | 实现 Cookie + Redis 权限校验 |
