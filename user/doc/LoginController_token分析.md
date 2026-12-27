# LoginController 登录与 token 分析

> 所属类：`com.imooc.user.controller.LoginController`
> 功能：买家/卖家登录成功后生成 token，写入 Redis（token_{UUID} → openid）并在 Cookie 中设置 openid、token
> 对应视频：第 9 章 Zuul 综合使用 · 9-5 模拟买家卖家登录功能实现（下）
> 相关文档：[模拟买家卖家登录功能实现（下）](../docs/guide/buyer-seller-login-lower.md)

---

## 1. 概述

- 函数定位：登录接口在 9-4（查用户、校验角色、写 openid Cookie）的基础上增加登录态：

```text
GET /login/buyer?openid=abc（或 /login/seller）
  → LoginController.buyer/seller
      → CookieUtil.get(request, "token")：已登录则直接返回成功
      → UserService.findByOpenid(openid) → UserInfoRepository → MySQL
      → 角色校验（BUYER / SELLER）
      → token = UUID.randomUUID().toString()
      → StringRedisTemplate.opsForValue().set("token_" + token, openid, 7200, SECONDS)
      → CookieUtil.set(response, "openid", openid, 7200)
      → CookieUtil.set(response, "token", token, 7200)
      → ResultVOUtil.success()
```

- 核心区别（9-4 上 vs 9-5 下）：

| 维度 | 9-4（上） | 9-5（下） |
|---|---|---|
| 已登录判断 | 无 | 先读 Cookie `token`，存在直接返回成功 |
| token 生成 | 无 | `UUID.randomUUID()` |
| Redis 写入 | 无 | `token_{UUID} = openid`，TTL 7200 秒 |
| Cookie | 只有 `openid` | `openid` + `token` |

- 命令示例：

```bash
curl -i -c cookies.txt "http://localhost:8083/login/buyer?openid=abc"
redis-cli -a 123456 keys "token_*"
```

- 限制条件：已登录判断只检查 Cookie 是否存在，未校验 Redis 中是否过期/有效；Redis 配置在 `config-repo/user-dev.yml`（本机密码 123456）。

## 2. 主流程图

### 2.1 登录与 token 写入流程

![登录与 token 写入流程](pic/LoginController_token_flow.svg)

### 2.2 已登录判断流程

![已登录判断流程](pic/LoginController_token_isLogin.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `LoginController.seller()` | 是 | 展开分析 | 登录主流程，含已登录判断、角色校验、Redis/Cookie 写入 |
| `LoginController.buyer()` | 是 | 对比说明 | 与 seller 结构一致，角色为 BUYER |
| `CookieUtil.get()` | 是 | 展开分析 | 循环遍历 Cookie，含判空与匹配分支 |
| `CookieUtil.set()` | 否 | 汇总表格 | 9-4 已有 |
| `StringRedisTemplate.opsForValue().set(...)` | 否 | 汇总表格 | Spring Data Redis 标准 API |

### 3.1 LoginController.seller（80-114 行）

```java
@GetMapping("/seller")
public ResultVO seller(@RequestParam("openid") String openid,
                       HttpServletRequest request,
                       HttpServletResponse response) {
    // 判断是否已登录
    Cookie cookie = CookieUtil.get(request, CookieConstant.TOKEN);
    if (cookie != null) {
        return ResultVOUtil.success();
    }
    // 1. 查用户 / 2. 判断角色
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

**要点**：

- **已登录短路**：通过 `CookieUtil.get(request, "token")` 判断请求是否已带 token Cookie，有则直接返回成功（45-49 / 84-88 行）；该方法只判 Cookie 存在，未校验 Redis；
- **token 生成**：`UUID.randomUUID().toString()` 每次登录生成新的 UUID；
- **Redis key 模板**：`String.format("token_%s", token)` 得到 `token_{UUID}`，value 为 openid，过期时间 7200 秒（`TimeUnit.SECONDS`）；
- **Cookie 写入**：`openid` 供 `/order/create` 鉴权使用，`token` 供 `/order/finish` 鉴权时到 Redis 查询映射（9-7）；
- **买家接口**（41-75 行）：流程与卖家完全相同，仅角色校验为 `RoleEnum.BUYER`。

#### 流程图

![登录与 token 写入流程](pic/LoginController_token_flow.svg)

### 3.2 CookieUtil.get（28-39 行）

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

**要点**：

- **空值保护**：请求未携带任何 Cookie 时 `getCookies()` 返回 `null`，先判空再遍历；
- **循环匹配**：按名称精确匹配 `equals`，找到返回该 Cookie；
- **未找到返回 null**：调用方需判空（登录接口以此判断是否已登录）。

#### 流程图

![已登录判断流程](pic/LoginController_token_isLogin.svg)

### 辅助说明

| 函数/类 | 说明 |
|---|---|
| `CookieUtil.set(response, name, value, maxAge)` | 9-4 已有，设置 Path=/、MaxAge=7200 并加入响应 |
| `RedisConstant.TOKEN_TEMPLATE` | `"token_%s"` |
| `CookieConstant` | `TOKEN="token"`、`OPENID="openid"`、`expire=7200` |
| `StringRedisTemplate` | Spring Boot 自动配置的 Redis 字符串操作模板，由 Lombok/Spring 注入 |
| `ResultVOUtil.success()` | 返回 `{"code":0,"msg":"成功","data":null}` |

**对象转换**：无 Entity/VO 转换；登录仅读取 `UserInfo.role` 做校验，openid 原样写入 Redis 与 Cookie。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 登录态由 token 承载 | Cookie 中放随机 UUID，Redis 中保存映射与过期时间，服务端可校验 |
| 双层校验 | Cookie openid 用于低价校验（买家接口），token + Redis 用于可撤销的登录态校验（卖家接口） |
| 设置过期时间 | Redis TTL 与 Cookie MaxAge 同为 7200 秒，过期后需重新登录 |
| 重复登录短路 | 已带 token Cookie 直接成功，避免重复写 Redis |
| 为网关鉴权做准备 | 9-7/9-8 的 AuthFilter 会读取这两个 Cookie 与 Redis 映射 |

## 5. 已知问题 / 风险

- **已登录判断不完整**：只判断 Cookie 存在，不校验 Redis 中是否还有效、对应哪个用户，过期/伪造 token 也会被认为已登录。
- **Cookie 可伪造 openid**：`openid` Cookie 无服务端校验，买家接口仅依赖它仍可被绕过（9-7 也仅校验非空）。
- **无HttpOnly/Secure/SameSite**：Cookie 易被 XSS 读取或明文传输，生产需加安全属性。
- **Redis 与 Cookie 过期不一致风险**：两处分别设置 7200 秒，存在短暂不一致；登出时需同时删除 Cookie 与 Redis。
- **前端/网关读取 Cookie 依赖 Path**：Cookie Path=/ 才能被网关和下游服务携带；跨域场景还需 SameSite/credentials 配置。
- **openid 参数未校验格式**：直接作为 Redis value 与 Cookie 值，存在注入/超长风险，需限制格式与长度。

## 6. 建议改进方向

1. 已登录判断同时校验 Redis 中 `token_{token}` 的存在与对应用户。
2. 退出登录接口：删除 Cookie 并删除 Redis 中 token 键。
3. Cookie 增加 HttpOnly、Secure、SameSite 属性；Cookie 值加密/签名。
4. 统一 token 生成与校验逻辑，封装 TokenService，避免 Controller 重复代码。
5. 与 9-7/9-8 网关鉴权配合时，由网关读取 token 并从 Redis 解析 openid 校验角色。
