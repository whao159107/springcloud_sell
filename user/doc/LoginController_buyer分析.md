# LoginController.buyer 函数分析

> 所属类：`com.imooc.user.controller.LoginController`
> 功能：买家登录，按 openid 查询用户、校验角色后把 openid 写入 Cookie
> 对应视频：第 9 章 Zuul 综合使用 · 9-4 模拟买家卖家登录功能实现（上）
> 相关文档：[模拟买家卖家登录功能实现（上）](../docs/guide/buyer-seller-login-upper.md)

---

## 1. 概述

- 函数定位：HTTP 入口 `/login/buyer`，按分层调用链：

```text
GET /login/buyer?openid=abc
  → LoginController.buyer(openid, response)
  → UserService.findByOpenid(openid)（接口）
  → UserServiceImpl.findByOpenid(openid)（@Service 实现）
  → UserInfoRepository.findByOpenid(openid)（Spring Data JPA 派生查询：where openid = ?）
  → UserInfo 实体 → MySQL user_info 表
  ← 校验 userInfo 非空、role == 1（买家）
  → CookieUtil.set(response, "openid", openid, 7200)
  → ResultVOUtil.success()
```

- 核心区别（买家登录 vs 卖家登录）：

| 维度 | `buyer` | `seller` |
|---|---|---|
| 请求路径 | `GET /login/buyer` | `GET /login/seller` |
| 角色校验 | `RoleEnum.BUYER`（1） | `RoleEnum.SELLER`（2） |
| 本节写 Cookie | `openid=参数值` | `openid=参数值` |
| 9-5 扩展 | 增加 token + Redis + 已登录判断 | 增加 token + Redis + 已登录判断 |

- 命令示例：

```bash
curl -i "http://localhost:8083/login/buyer?openid=abc"
# 返回 {"code":0,"msg":"成功","data":null}，响应头 Set-Cookie: openid=abc; Path=/; Max-Age=7200
```

- 限制条件：依赖 MySQL `SpringCloud_Sell.user_info` 中存在 `openid=abc` 且 `role=1` 的记录；本分支尚未生成 token/写入 Redis；Cookie 未设置 HttpOnly/Secure。

## 2. 主流程图

### 2.1 分层调用图

![LoginController.buyer 分层调用图](pic/LoginController_buyer_layered.svg)

### 2.2 buyer 登录判定流程

![LoginController.buyer 登录判定流程](pic/LoginController_buyer_flow.svg)

## 3. 主要函数分析

### 主要函数清单

| 函数名 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `LoginController.buyer()` | 是 | 展开分析 | 入口函数，含查用户、角色校验分支与 Cookie 写入 |
| `UserServiceImpl.findByOpenid()` | 是 | 展开分析 | Service 实现，调用 Repository |
| `UserInfoRepository.findByOpenid()` | 是 | 展开分析 | JPA 派生查询，对应 SQL 条件 |
| `CookieUtil.set()` | 否 | 汇总表格 | 构造 Cookie 并加入 response |
| `ResultVOUtil.success()/error()` | 否 | 汇总表格 | 响应包装 |
| `RoleEnum` / `ResultEnum` 常量 | 否 | 汇总表格 | 枚举定义 |

### 3.1 LoginController.buyer（32-50 行）

```java
@GetMapping("/buyer")
public ResultVO buyer(@RequestParam("openid") String openid,
                      HttpServletResponse response) {
    // 1. openid和数据库里的数据是否匹配
    UserInfo userInfo = userService.findByOpenid(openid);
    if (userInfo == null) {
        return ResultVOUtil.error(ResultEnum.LOGIN_FAIL);
    }

    // 2. 判断角色
    if (!RoleEnum.BUYER.getCode().equals(userInfo.getRole())) {
        return ResultVOUtil.error(ResultEnum.ROLE_ERROR);
    }

    // 3. cookie里设置openid=abc
    CookieUtil.set(response, CookieConstant.OPENID, openid, CookieConstant.expire);

    return ResultVOUtil.success();
}
```

**要点**：

- **请求参数**：`@RequestParam("openid")` 必填，缺失时 Spring 返回 400；`HttpServletResponse` 用于写 Cookie；
- **第一步查用户**：调用 `userService.findByOpenid(openid)`，返回 `null` 时返回 `ResultEnum.LOGIN_FAIL`（code=1，msg="登录失败"）；
- **第二步判角色**：`!RoleEnum.BUYER.getCode().equals(userInfo.getRole())` 时返回 `ROLE_ERROR`（code=2，msg="角色权限有误"）；此处用 `equals` 比较 `Integer`，避免包装类引用比较陷阱；
- **第三步写 Cookie**：`CookieUtil.set(response, "openid", openid, 7200)`，Path 为 `/`、MaxAge=7200 秒；
- **返回值**：统一 `ResultVO`（code=0，msg="成功"，data=null）。

#### 流程图

![LoginController.buyer 登录判定流程](pic/LoginController_buyer_flow.svg)

### 3.2 UserServiceImpl.findByOpenid（21-24 行）

```java
@Override
public UserInfo findByOpenid(String openid) {
    return userInfoRepository.findByOpenid(openid);
}
```

**要点**：

- **分层职责**：`UserService` 为接口，`UserServiceImpl` 标注 `@Service` 并由 Spring 注入；
- **9-3 → 9-4 变化**：9-3 返回 `null` 占位，本节改为真实调用 `userInfoRepository.findByOpenid(openid)`；
- **无额外业务逻辑**：直接转发给 Repository，查询在下一层完成。

### 3.3 UserInfoRepository.findByOpenid（9-12 行）

```java
public interface UserInfoRepository extends JpaRepository<UserInfo, String> {
    UserInfo findByOpenid(String openid);
}
```

**要点**：

- **方法名派生查询**：Spring Data JPA 解析 `findByOpenid` 生成 `where openid = ?`，返回实体 `UserInfo`；
- **返回单条**：若数据库存在多个相同 openid 会抛 `IncorrectResultSizeDataAccessException`，实际 openid 应唯一；
- **实体映射**：`UserInfo` → 表 `user_info`，这是数据访问终点。

### 辅助函数/类

| 函数/类 | 说明 |
|---|---|
| `CookieUtil.set(response, name, value, maxAge)` | 新建 `Cookie`，设置 `path="/"`、`maxAge`，加入 response |
| `ResultVOUtil.success()` | 构造 code=0、msg="成功"、data=null 的 `ResultVO` |
| `ResultVOUtil.error(ResultEnum)` | 按枚举设置 code、msg |
| `CookieConstant` | `OPENID="openid"`、`TOKEN="token"`、`expire=7200` |
| `RoleEnum` | BUYER(1,"买家")、SELLER(2,"卖家")，getter 由 Lombok `@Getter` 生成 |
| `ResultEnum` | LOGIN_FAIL(1,"登录失败")、ROLE_ERROR(2,"角色权限有误") |
| `LoginController.seller`（55-73 行） | 与 buyer 结构一致，仅角色校验改为 `RoleEnum.SELLER` |

**对象转换**：`LoginController` 直接读取 `UserInfo` 实体字段（`role`），不涉及 Entity→VO 拷贝；响应仅返回状态码/消息，`data` 为 `null`。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 登录校验三步 | 查用户（openid）→ 校验角色 → 写 Cookie |
| 分层清晰 | Controller → Service 接口 → ServiceImpl → Repository → Entity → DB |
| 统一返回结构 | `ResultVO` + `ResultVOUtil` + `ResultEnum` |
| 角色与数据统一 | `RoleEnum` 的 code 与 `user_info.role` 字段一致（1/2） |
| Cookie 用于会话识别 | Path=/ 便于全站携带，9-5 起加入 token 及 Redis 映射 |

## 5. 已知问题 / 风险

- **openid 明文 Cookie 可伪造**：客户端篡改 `openid` 即可冒充买家下单，必须配合服务端 token/Redis 校验（9-5、9-7）。
- **无登录态校验**：重复登录会重复写 Cookie/（9-5 将增加已登录判断与 token）。
- **用户不存在与角色错误的提示**：返回结构一致但业务靠 code 区分，调用方需处理；不同错误码可能泄露账号是否存在。
- **Cookie 安全属性缺失**：未设置 `HttpOnly`、`Secure`，存在 XSS 窃取与明文传输风险。
- **openid 来自 URL 参数**：容易被日志记录/分享泄露，真实场景由微信 OAuth2 授权码换取 openid。
- **依赖数据库数据**：`user_info` 中需预先存在 `openid=abc`（role=1）与 `openid=xyz`（role=2）数据。

## 6. 建议改进方向

1. 9-5 引入 token（UUID + Redis 映射 + 过期时间），Cookie 中携带 token 并由网关校验。
2. Cookie 增加 `HttpOnly`、`Secure`、`SameSite` 属性；生产使用 HTTPS。
3. 使用真实的 OAuth2/微信授权登录替换直接传 openid 的模拟方式。
4. 抽取 buyer/seller 公共登录逻辑，减少重复代码（模板方法或私有方法）。
5. 返回更规范的错误结构与 HTTP 状态码，并补充登录审计日志。
