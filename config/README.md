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
├── doc
│   ├── ConfigServer_layered分析.md
│   └── pic
└── src
    ├── main
    │   ├── java
    │   │   └── com/imooc/config
    │   │       └── ConfigApplication.java   # 启动类
    │   └── resources
    │       └── application.yml              # Config Server 与远程 Git 仓库配置
    └── test
        └── java
            └── com/imooc/config
                └── ConfigApplicationTests.java
```

配置文件位于 Gitee 公开仓库 `https://gitee.com/wubey/springcloudmuke_repo.git` 的根目录（`master` 分支）：

- `order.yml`
- `order-test.yml`
- `order-dev.yml`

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

- `http://localhost:8081/order/default`
- `http://localhost:8081/order-default.yml`
- `http://localhost:8081/order-test.yml`
- `http://localhost:8081/order/test`
- `http://localhost:8081/order-dev.yml`

接口格式为 `/{application}/{profile}`、`/{application}-{profile}.yml` 或 `/{label}/{application}-{profile}.yml`；`/order.yml` 不是合法路由（返回 404），默认配置请用 `/order/default`。

### 配置仓库说明

当前配置仓库已迁移到 Gitee 公开仓库，无需配置账号密码，也无需 JGit 代理参数。若改用需要代理的远程仓库（如 GitHub），可在 JVM 启动参数中添加：

```text
-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=26423 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=26423
```

## 文档

- [Config Server 配置说明](docs/guide/configure-config-server.md)
- [配置仓库迁移至 Gitee 说明](docs/guide/switch-config-repo-to-gitee.md)
- [Spring Cloud Bus 配置动态刷新实操](docs/guide/spring-cloud-bus.md)
- [Config Server 分析](doc/ConfigServer_layered分析.md)
- [Spring Cloud Bus 配置动态刷新分析](doc/SpringCloudBus配置动态刷新分析.md)
