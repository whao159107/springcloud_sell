# 模拟买家卖家登录功能实现（下）

> 分支：`zuul_9.5`
> 对应课程：第 9 章 Zuul 综合使用 · 9-5 模拟买家卖家登录功能实现（下）
> 相关文档：[LoginController 登录与 token 分析](../doc/LoginController_token分析.md) | [模拟买家卖家登录功能实现（上）](buyer-seller-login-upper.md)

## 1. 本节目标

在 9-4 登录接口基础上补齐登录态：

1. 登录成功生成 `token = UUID.randomUUID().toString()`；
2. Redis 写入 `token_{UUID} = openid`，过期时间 `CookieConstant.expire`（7200 秒）；
3. Cookie 写入 `openid` 与 `token`（Path=/，MaxAge=7200）；
4. 登录前先判断请求是否已带 `token` Cookie，若是则直接返回成功（避免重复登录）。

## 2. 关键实现

### 2.1 常量

`constant/RedisConstant`：

```java
public interface RedisConstant {
    String TOKEN_TEMPLATE = "token_%s";
}
```

`CookieConstant`（9-4 已建）：

```java
public interface CookieConstant {
    String TOKEN = "token";
    String OPENID = "openid";
    Integer expire = 7200;
}
```

### 2.2 CookieUtil.get

```java
public static Cookie get(HttpServletRequest request, String name) {
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie;
            }
        }
    }
    return null;
}
```

### 2.3 LoginController 改造

注入 `StringRedisTemplate`，买家/卖家登录方法都增加 `HttpServletRequest` 参数：

```java
@Autowired
private StringRedisTemplate stringRedisTemplate;

@GetMapping("/seller")
public ResultVO seller(@RequestParam("openid") String openid,
                       HttpServletRequest request,
                       HttpServletResponse response) {
    // 判断是否已登录
    Cookie cookie = CookieUtil.get(request, CookieConstant.TOKEN);
    if (cookie != null) {
        return ResultVOUtil.success();
    }
    // 1. openid 查用户 → 2. 判断角色（同 9-4）
    ...
    // 3. redis设置key=UUID, value=openid
    String token = UUID.randomUUID().toString();
    Integer expire = CookieConstant.expire;
    stringRedisTemplate.opsForValue().set(String.format(RedisConstant.TOKEN_TEMPLATE, token),
            openid, expire, TimeUnit.SECONDS);

    // 4. cookie里设置openid=xyz, token
    CookieUtil.set(response, CookieConstant.OPENID, openid, CookieConstant.expire);
    CookieUtil.set(response, CookieConstant.TOKEN, token, CookieConstant.expire);

    return ResultVOUtil.success();
}
```

买家接口 `/login/buyer` 做同样改造（角色校验仍为 `BUYER`）。

> 课程中买家登录返回 `openid=abc`，卖家登录返回 `token=UUID` + `redis key=UUID, value=xyz`。
> 本项目买家/卖家登录均写入 `openid` + `token` 两个 Cookie，并统一以 `token_{UUID}` 作为 Redis key，
> 以便网关 9-7/9-8 的鉴权逻辑统一读取（`token_{token}` → openid）。

## 3. 测试

前置：Redis（`localhost:6379`）已启动，user（8083）已启动。

```bash
# 1. 买家登录，浏览器/客户端保存 Cookie；观察 Set-Cookie 含 openid 与 token
curl -i -c cookies-buyer.txt "http://localhost:8083/login/buyer?openid=abc"

# 2. 带 Cookie 再次调用（已登录判断：直接返回成功，不生成新 token）
curl -i -b cookies-buyer.txt "http://localhost:8083/login/buyer?openid=abc"

# 3. 卖家登录
curl -i -c cookies-seller.txt "http://localhost:8083/login/seller?openid=xyz"

# 4. 查看 Redis 中 token 映射（token_{UUID} -> xyz）与过期时间
redis-cli -a 123456 keys "token_*"
redis-cli -a 123456 ttl "<上一步得到的 key>"
```

## 4. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `user/server/src/main/java/com/imooc/user/constant/RedisConstant.java` | Redis key 模板 `token_%s` |
| `user/server/src/main/java/com/imooc/user/utils/CookieUtil.java` | 新增 `get(HttpServletRequest, name)` |
| `user/server/src/main/java/com/imooc/user/controller/LoginController.java` | 注入 StringRedisTemplate，生成 token、写 Redis 与 Cookie、已登录判断 |
