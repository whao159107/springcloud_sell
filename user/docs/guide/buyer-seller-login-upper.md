# 模拟买家卖家登录功能实现（上）

> 分支：`zuul_9.4`
> 对应课程：第 9 章 Zuul 综合使用 · 9-4 模拟买家卖家登录功能实现（上）
> 相关文档：[LoginController.buyer 函数分析](../doc/LoginController_buyer分析.md) | [Zuul 鉴权和添加用户服务](../../../api-gateway/docs/guide/zuul-auth-and-user-service.md)

## 1. 本节目标

实现用户服务的登录接口：

- `GET /login/buyer?openid=abc`：校验 openid 对应买家 → 写入 Cookie `openid=abc`；
- `GET /login/seller?openid=xyz`：校验 openid 对应卖家 → 写入 Cookie `openid=xyz`。

> 本节只写入 `openid` Cookie；token 生成、Redis 存储与「已登录判断」在 9-5 实现。

## 2. 实现 UserService 查询

`UserServiceImpl.findByOpenid` 改为调用仓储：

```java
@Override
public UserInfo findByOpenid(String openid) {
    return userInfoRepository.findByOpenid(openid);
}
```

`UserInfoRepository.findByOpenid` 是 Spring Data JPA 方法名派生查询，对应 SQL：`select ... from user_info where openid = ?`。

## 3. 新增 LoginController

`user/server/src/main/java/com/imooc/user/controller/LoginController.java`：

```java
@RestController
@RequestMapping("/login")
public class LoginController {

    @Autowired
    private UserService userService;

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

    @GetMapping("/seller")
    public ResultVO seller(@RequestParam("openid") String openid,
                           HttpServletResponse response) {
        // 1. openid和数据库里的数据是否匹配
        UserInfo userInfo = userService.findByOpenid(openid);
        if (userInfo == null) {
            return ResultVOUtil.error(ResultEnum.LOGIN_FAIL);
        }
        // 2. 判断角色
        if (!RoleEnum.SELLER.getCode().equals(userInfo.getRole())) {
            return ResultVOUtil.error(ResultEnum.ROLE_ERROR);
        }
        // 3. cookie里设置openid
        CookieUtil.set(response, CookieConstant.OPENID, openid, CookieConstant.expire);
        return ResultVOUtil.success();
    }
}
```

## 4. 配套类

| 类 | 说明 |
|---|---|
| `VO/ResultVO` | 统一响应：`code`、`msg`、`data` |
| `utils/ResultVOUtil` | `success()` / `success(object)` / `error(ResultEnum)` |
| `enums/ResultEnum` | `LOGIN_FAIL(1, "登录失败")`、`ROLE_ERROR(2, "角色权限有误")` |
| `enums/RoleEnum` | `BUYER(1, "买家")`、`SELLER(2, "卖家")`，对应 `user_info.role` |
| `constant/CookieConstant` | `TOKEN="token"`、`OPENID="openid"`、`expire=7200`（秒） |
| `utils/CookieUtil.set` | 写 Cookie：`Path=/`、`MaxAge=expire` |

## 5. 启动与测试

前置：Eureka、Config、MySQL（`user_info` 表中有 `openid=abc` 买家与 `openid=xyz` 卖家数据）已就绪，启动 `UserApplication`（端口 `8083`，课程为 `8007`）。

```bash
# 买家登录成功：返回 {"code":0,"msg":"成功","data":null}，响应头 Set-Cookie: openid=abc
curl -i "http://localhost:8083/login/buyer?openid=abc"

# 卖家登录成功（本节同样只设置 openid cookie）
curl -i "http://localhost:8083/login/seller?openid=xyz"

# 角色错误：卖家账号调用买家登录 → {"code":2,"msg":"角色权限有误"}
curl "http://localhost:8083/login/buyer?openid=xyz"

# 用户不存在：{"code":1,"msg":"登录失败"}
curl "http://localhost:8083/login/buyer?openid=not_exist"
```

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `user/server/src/main/java/com/imooc/user/service/impl/UserServiceImpl.java` | 实现 `findByOpenid` 查询 |
| `user/server/src/main/java/com/imooc/user/controller/LoginController.java` | 买家/卖家登录接口 |
| `user/server/src/main/java/com/imooc/user/VO/ResultVO.java` | 统一响应对象 |
| `user/server/src/main/java/com/imooc/user/utils/ResultVOUtil.java` | 响应构造工具 |
| `user/server/src/main/java/com/imooc/user/enums/ResultEnum.java` | 结果码枚举 |
| `user/server/src/main/java/com/imooc/user/enums/RoleEnum.java` | 角色枚举 |
| `user/server/src/main/java/com/imooc/user/constant/CookieConstant.java` | Cookie 常量 |
| `user/server/src/main/java/com/imooc/user/utils/CookieUtil.java` | Cookie 写工具 |
