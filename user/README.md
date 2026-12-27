# user

基于 Spring Cloud Netflix Eureka 的用户服务模块，提供用户信息查询与买家/卖家模拟登录能力，配合 `api-gateway` 完成鉴权。

## 技术栈

- Java 8
- Spring Boot 2.5.3
- Spring Cloud 2020.0.6
- Spring Cloud Starter Netflix Eureka Client
- Spring Cloud Config Client（含 bootstrap starter）
- Spring Boot Starter Web
- Spring Boot Starter Data JPA
- Spring Boot Starter Data Redis
- MySQL Connector/J
- Lombok

## 项目结构

```text
user
├── pom.xml                                  # 聚合父工程
└── server
    ├── pom.xml                              # user-server
    └── src/main
        ├── java/com/imooc/user
        │   ├── UserApplication.java         # 启动类
        │   ├── dataobject/UserInfo.java     # 用户实体（user_info 表）
        │   ├── repository/UserInfoRepository.java
        │   ├── service/UserService.java
        │   └── service/impl/UserServiceImpl.java
        └── resources
            ├── bootstrap.yml                # 应用名、配置中心、Eureka
            └── application.yml              # 端口 8083
```

## 构建与运行

环境要求：JDK 8、Maven 3.x、MySQL（`SpringCloud_Sell` 库，含 `user_info` 表）、Redis；先启动 `eurkea`（8761）、`config`（8081）。

```bash
# 编译
mvn -DskipTests compile

# 运行（IDEA 中运行 UserApplication）
```

端口 `8083`（课程中 user 服务使用 8007，本项目避开已有模块端口改用 8083）。

## 配置说明

- `bootstrap.yml`：应用名 `user`，通过 Eureka 发现配置中心 `config`，profile `dev`；
- `config-repo/user-dev.yml`：数据源（MySQL `SpringCloud_Sell`）、JPA、Redis（`localhost:6379`）与 Eureka 配置；
- Redis 中保存登录 token：`token_{UUID} = openid`（9-5 起）。

## 文档

- [Zuul 鉴权和添加用户服务](../api-gateway/docs/guide/zuul-auth-and-user-service.md)
- [模拟买家卖家登录功能实现（上）](docs/guide/buyer-seller-login-upper.md) / [LoginController.buyer 函数分析](doc/LoginController_buyer分析.md)
- [模拟买家卖家登录功能实现（下）](docs/guide/buyer-seller-login-lower.md) / [LoginController 登录与 token 分析](doc/LoginController_token分析.md)
