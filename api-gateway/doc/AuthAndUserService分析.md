# 网关鉴权与用户服务分析

> 所属模块：`api-gateway`、`user`
> 功能：建立网关鉴权过滤器骨架与用户服务模块（实体、仓储、服务），为买家/卖家登录与权限校验做基础
> 对应视频：第 9 章 Zuul 综合使用 · 9-3 Zuul鉴权和添加用户服务
> 相关文档：[Zuul 鉴权和添加用户服务](../docs/guide/zuul-auth-and-user-service.md)

---

## 1. 概述

- 函数定位：本节包含两条主线：
  1. 网关鉴权：`AuthFilter` 位于网关前置过滤器链（替代 9-1 的 TokenFilter），规则为 `/order/create` 仅买家、`/order/finish` 仅卖家、`/product/list` 所有人可访问；
  2. 用户服务：新增 `user` 模块，提供 `UserInfo` 实体、`UserInfoRepository.findByOpenid` 派生查询与 `UserService.findByOpenid` 服务接口（9-3 先返回 `null` 占位）。
- 核心区别（课程 Zuul vs 本项目 Spring Cloud Gateway）：

| 维度 | 课程 Zuul | 本项目 Spring Cloud Gateway |
|---|---|---|
| 鉴权过滤器 | `AuthFilter extends ZuulFilter`，`PRE_TYPE`，`PRE_DECORATION_FILTER_ORDER - 1` | `AuthFilter implements GlobalFilter, Ordered`，`getOrder = HIGHEST_PRECEDENCE + 10` |
| 角色判断 | 课程先写注释骨架，9-7/9-8 用 Cookie + Redis 实现 | 同左，按步骤在后续分支实现 |
| 网关路由 | Zuul 按 serviceId 自动生成 `/order/**` | Gateway 需在 `api-gateway-dev.yml` 显式配置 `Path=/order/**` |
| 用户服务模块 | 新建 `user`（多模块：user + server），端口 8007 | 新建 `user`（user + server），端口 8083 避开已有模块端口 |

- 调用链（目标，9-7/9-8 完成校验后）：

```text
浏览器/客户端
  → api-gateway AuthFilter（Pre）
      /order/create：校验 Cookie openid
      /order/finish：校验 Cookie token + Redis token_{token}
  → 路由转发 lb://order / lb://product
用户登录
  → user LoginController（/login/buyer、/login/seller，9-4/9-5 实现）
      → UserService.findByOpenid(openid)
      → UserInfoRepository.findByOpenid(openid)（JPA 派生查询：where openid = ?）
      → MySQL user_info
```

- 命令示例：

```bash
# 编译用户服务
cd user && mvn -DskipTests compile

# 启动 user 后查看 Eureka 注册情况
open http://localhost:8761
```

- 限制条件：本分支 `AuthFilter` 尚未校验（直接放行），`UserServiceImpl.findByOpenid` 返回 `null`；`user-dev.yml` 需同步到配置中心远程仓库；依赖 MySQL 中存在 `user_info` 表与示例数据（openid=abc 买家、openid=xyz 卖家）。

## 2. 主流程图

### 2.1 网关鉴权与用户服务关系

![网关鉴权与用户服务关系](pic/AuthUserService_overview.svg)

## 3. 主要函数/类分析

### 主要分析项清单

| 项 | 是否主要 | 处理方式 | 理由 |
|---|---|---|---|
| `AuthFilter.filter` | 是 | 展开分析 | 网关鉴权入口（骨架，TODO 9-7/9-8） |
| `UserApplication.main` | 否 | 汇总表格 | 启动类 |
| `UserInfo` 实体 | 是 | 展开分析 | 表映射与字段说明 |
| `UserInfoRepository.findByOpenid` | 是 | 展开分析 | Spring Data JPA 方法名派生查询 |
| `UserService.findByOpenid` / `UserServiceImpl.findByOpenid` | 是 | 展开分析 | 服务接口与占位实现 |
| 配置类（`bootstrap.yml`、`application.yml`、`user-dev.yml`） | 否 | 汇总表格 | 配置说明 |

### 3.1 AuthFilter.filter（26-30 行）

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    // TODO 9-7/9-8：根据 Cookie 与 Redis 中的登录信息校验接口访问权限
    return chain.filter(exchange);
}
```

**要点**：

- **骨架阶段**：本节仅给出权限规则注释与过滤器框架，所有请求直接 `chain.filter(exchange)` 放行；
- **替代 TokenFilter**：9-1 的 TokenFilter 只检查 token 参数存在性，无法按接口区分买家/卖家；本节移除 TokenFilter，由 AuthFilter 统一承担鉴权；
- **顺序**：`getOrder()` 返回 `HIGHEST_PRECEDENCE + 10`（33-35 行），在路由转发前执行；
- **权限规则**：`/order/create` 只能买家访问、`/order/finish` 只能卖家访问、`/product/list` 都可访问（类注释 13-18 行）。

### 3.2 UserInfo 实体（13-37 行）

```java
@Data
@Entity
public class UserInfo {
    @Id
    private String id;
    private String username;
    private String password;
    private String openid;
    private Integer role;
    private Date createTime;
    private Date updateTime;
}
```

**要点**：

- **表映射**：类名 `UserInfo` 经 Spring Boot 默认命名策略映射到表 `user_info`；字段对应数据库列 `id/username/password/openid/role/create_time/update_time`；
- **主键**：`id` 为 `String`（`@Id`），由业务生成/录入；
- **角色字段**：`role` 为 `Integer`，1 买家、2 卖家（与 `RoleEnum` 对应，9-4 定义）；
- **示例数据**（SpringCloud_Sell.sql）：`openid=abc` 为买家、`openid=xyz` 为卖家，用于 9-4/9-5 登录演示。

### 3.3 UserInfoRepository.findByOpenid（9-12 行）

```java
public interface UserInfoRepository extends JpaRepository<UserInfo, String> {
    UserInfo findByOpenid(String openid);
}
```

**要点**：

- **Spring Data JPA 方法名派生查询**：`findByOpenid` 对应 SQL 条件 `where openid = ?`，返回单条 `UserInfo`（多条时抛异常）；
- **主键类型**：继承 `JpaRepository<UserInfo, String>`，支持 `findById` 等标准方法（9-6 订单服务类似使用 `findById`）。

### 3.4 UserService / UserServiceImpl.findByOpenid

`UserService`（5-11 行）：

```java
public interface UserService {
    UserInfo findByOpenid(String openid);
}
```

`UserServiceImpl`（12-25 行）：

```java
@Service
public class UserServiceImpl implements UserService {
    @Autowired
    private UserInfoRepository userInfoRepository;

    @Override
    public UserInfo findByOpenid(String openid) {
        return null;
    }
}
```

**要点**：

- **分层**：Controller（9-4 新增）→ `UserService` 接口 → `UserServiceImpl` → `UserInfoRepository` → `UserInfo` 实体 → MySQL `user_info`；
- **本分支状态**：依赖注入已就绪，方法体返回 `null` 占位；9-4 改为 `return userInfoRepository.findByOpenid(openid);`；
- **空值语义**：`findByOpenid` 查不到用户时返回 `null`，调用方（LoginController）需判空并返回 `LOGIN_FAIL`。

### 3.5 辅助说明

| 类/文件 | 说明 |
|---|---|
| `UserApplication`（10-17 行） | `@SpringBootApplication` + `@EnableDiscoveryClient` 启动并注册到 Eureka |
| `user/server/src/main/resources/bootstrap.yml` | `spring.application.name: user`，通过 Eureka 发现配置中心 `config`，profile=dev |
| `user/server/src/main/resources/application.yml` | `server.port: 8083` |
| `config-repo/user-dev.yml` | 数据源（MySQL `SpringCloud_Sell`）、JPA、Redis、Eureka |
| `config-repo/api-gateway-dev.yml` | 新增 `order` 路由（`Path=/order/**` → `lb://order`） |

**对象转换**：本节 `UserServiceImpl` 直接返回实体 `UserInfo`，无 DTO/VO 转换；9-4 的 LoginController 会按需读取实体字段并写入 Cookie/Redis，同样不涉及对象拷贝。

## 4. 设计要点总结

| 要点 | 说明 |
|---|---|
| 网关集中鉴权 | 权限规则统一在网关 `AuthFilter` 中，不分散到各业务服务 |
| 按接口区分角色 | 下单仅买家、完结订单仅卖家、商品列表开放 |
| 新服务按微服务规范搭建 | 独立模块 + Eureka 注册 + Config Client + JPA + Redis |
| 先骨架后实现 | 9-3 建立 AuthFilter 与 user 服务骨架，9-4~9-8 逐步补齐登录与校验 |
| Gateway 路由显式化 | 相比 Zuul 自动路由，Gateway 需显式配置 `/order/**` 路由 |

## 5. 已知问题 / 风险

- **AuthFilter 目前无鉴权**：骨架阶段直接放行，任意请求可访问 `/order/create`、`/order/finish`，必须在 9-7/9-8 完成校验。
- **`UserServiceImpl.findByOpenid` 返回 null**：9-4 前登录查询必然判空失败，属于阶段内占位实现。
- **user-dev.yml 需同步远程配置仓库**：本仓库 `config-repo` 只是副本，未同步到 Gitee `springcloudmuke_repo` 时配置中心无法下发。
- **数据库依赖**：需要 `SpringCloud_Sell.user_info` 表与示例数据存在，且 `role` 值与 `RoleEnum` 一致（1/2）。
- **端口差异**：课程 user 服务为 8007，本项目为 8083，文档与测试命令需按本项目端口执行。
- **路径差异**：课程网关鉴权路径为 `/order/order/create`（order 有 context-path），本项目为 `/order/create`，后续实现需按实际 Controller 路径判断。

## 6. 建议改进方向

1. 9-4/9-5 完成 LoginController 与 Redis token 机制后，在 AuthFilter 中按 Cookie/Redis 校验角色。
2. 使用枚举统一角色值（`RoleEnum`）与接口权限配置，避免字符串/魔法值散落。
3. 生产环境使用 OAuth2 / JWT 等标准鉴权方案，而非手工 Cookie + Redis 映射。
4. 网关增加统一异常/鉴权失败响应结构（JSON），而非仅返回 401 状态码。
5. 为 user 服务补充 `user_info` 表的初始化脚本与集成测试。
