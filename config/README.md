# config

基于 Spring Cloud Config Server 的统一配置中心模块，为微服务架构提供集中式、按环境分组的配置管理能力。

## 技术栈

- Java 8
- Spring Boot 2.5.3
- Spring Cloud 2020.0.6
- Spring Cloud Config Server
- Spring Cloud Starter Netflix Eureka Client

## 项目结构

```text
config
├── pom.xml
└── src
    ├── main
    │   ├── java
    │   │   └── com/imooc/config
    │   │       └── ConfigApplication.java   # 启动类
    │   └── resources
    │       └── application.yml              # Config Server 与 Git 仓库配置
    └── test
        └── java
            └── com/imooc/config
                └── ConfigApplicationTests.java
```

`application.yml` 中 Git 仓库地址/账号密码按视频配置为远程 Gitee 仓库 `https://gitee.com/SpringCloud_Sell/config-repo`（视频中的凭据现已失效，需替换为可访问仓库）。仓库内配置文件约定：

- `master` 分支：`order.yml`、`order-test.yml`
- `release` 分支：`order-dev.yml`

## 构建与运行

环境要求：JDK 8、Maven 3.x，并先启动 `eurkea` 注册中心（端口 `8761`）。

```bash
# 编译
mvn clean compile

# 打包
mvn clean package

# 运行
mvn spring-boot:run
```

启动后监听 `8081` 端口，可通过以下地址验证：

- `http://localhost:8081/order.yml`
- `http://localhost:8081/order-test.yml`
- `http://localhost:8081/order/test`
- `http://localhost:8081/release/order-dev.yml`

## 文档

- [Config Server 配置说明](docs/guide/configure-config-server.md)
