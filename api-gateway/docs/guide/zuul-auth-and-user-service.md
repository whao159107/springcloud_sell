# Zuul 鉴权和添加用户服务

> 分支：`zuul_9.3`
> 对应课程：第 9 章 Zuul 综合使用 · 9-3 Zuul鉴权和添加用户服务
> 相关文档：[网关鉴权与用户服务分析](../doc/AuthAndUserService分析.md) | [Zuul：限流](zuul-rate-limit.md)

## 1. 鉴权设计

网关统一鉴权规则：

| 接口 | 允许访问角色 | 后续校验依据（9-7/9-8 完善） |
|---|---|---|
| `/order/create` 创建订单 | 买家 | Cookie 中有 `openid` |
| `/order/finish` 完结订单 | 卖家 | Cookie 中有 `token`，且 Redis 中 `token_{token}` 有值 |
| `/product/list` 商品列表 | 所有用户 | 无需登录 |

本节先建立鉴权过滤器骨架 `AuthFilter`（9-1 的 `TokenFilter` 只校验 token 参数是否存在，无法区分角色，这里将其移除并由 `AuthFilter` 接管）：

```java
@Component
public class AuthFilter implements GlobalFilter, Ordered {
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // TODO 9-7/9-8：根据 Cookie 与 Redis 中的登录信息校验接口访问权限
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 10; }
}
```

> 课程中 `AuthFilter` 继承 `ZuulFilter`、类型 `PRE_TYPE`、order 为 `PRE_DECORATION_FILTER_ORDER - 1`；
> Gateway 中对应 `GlobalFilter`，order 排在路由转发之前。

## 2. 新增用户服务 user 模块

仿照 order/product 的聚合结构新增 `user` 模块：

```text
user
├── pom.xml                        # 聚合父工程（Boot 2.5.3 / Cloud 2020.0.6）
└── server
    ├── pom.xml                    # user-server：Web、Eureka、Config Client、JPA、Redis、MySQL、Lombok
    └── src/main
        ├── java/com/imooc/user
        │   ├── UserApplication.java
        │   ├── dataobject/UserInfo.java
        │   ├── repository/UserInfoRepository.java
        │   ├── service/UserService.java
        │   └── service/impl/UserServiceImpl.java
        └── resources
            ├── bootstrap.yml      # 应用名 user、配置中心、Eureka
            └── application.yml    # 端口 8083
```

- `UserInfo` 实体映射数据库表 `user_info`（字段：id、username、password、openid、role、create_time、update_time；`role`：1 买家，2 卖家）；
- `UserInfoRepository extends JpaRepository<UserInfo, String>`，新增派生查询 `UserInfo findByOpenid(String openid)`（等价 SQL：`where openid = ?`）；
- `UserService` / `UserServiceImpl` 定义 `findByOpenid(String openid)`，本节先返回 `null`，9-4 实现真实查询；
- `bootstrap.yml`：

```yaml
spring:
  application:
    name: user
  cloud:
    config:
      fail-fast: false
      discovery:
        enabled: true
        service-id: config
      profile: dev
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8761/eureka/
```

- `config-repo/user-dev.yml`：数据源（MySQL `SpringCloud_Sell`）、JPA、Redis（`localhost:6379`）、Eureka；
  Config Server 读取的是远程配置仓库，本文件需同步到 Gitee `springcloudmuke_repo`。

## 3. 网关路由补充

课程中 Zuul 会按 `serviceId` 自动生成 `/order/**` 路由；Spring Cloud Gateway 需显式配置。
本节在 `config-repo/api-gateway-dev.yml` 增加订单路由，使 `/order/create`、`/order/finish` 可经网关访问：

```yaml
        - id: order
          uri: lb://order
          predicates:
            - Path=/order/**
```

> 说明：本项目 order 模块的 Controller 路径为 `@RequestMapping("/order")`，因此网关鉴权路径对应 `/order/create`、`/order/finish`。
> 课程中请求路径为 `/order/order/create`（order 服务配置了 context-path），本项目按实际路径适配。

## 4. 登录接口约定（API.md，9-4/9-5 实现）

| 接口 | 参数 | 返回行为 |
|---|---|---|
| `GET /login/buyer` | `openid=abc` | 校验为买家，Cookie 设置 `openid=abc`（9-5 增加 `token`） |
| `GET /login/seller` | `openid=xyz` | 校验为卖家，Cookie 设置 `token=UUID`，Redis 设置 `key=UUID, value=xyz` |

用户服务端口在本项目使用 `8083`（课程为 `8007`，避免与已有模块端口冲突）。

## 5. 启动与验证

启动顺序：`eurkea` → `config` → `user`（8083）。浏览器访问 `http://localhost:8761` 应能看到 `USER` 服务实例。

## 6. 本节涉及文件

| 文件 | 说明 |
|---|---|
| `api-gateway/src/main/java/com/imooc/apigateway/filter/AuthFilter.java` | 鉴权过滤器骨架（替代 TokenFilter） |
| `config-repo/api-gateway-dev.yml` | 新增 `order` 路由 |
| `user/pom.xml`、`user/server/pom.xml` | 用户服务模块与依赖 |
| `user/server/src/main/java/com/imooc/user/**` | 启动类、实体、仓储、服务骨架 |
| `user/server/src/main/resources/bootstrap.yml`、`application.yml` | 配置与端口 |
| `config-repo/user-dev.yml` | 用户服务配置 |
