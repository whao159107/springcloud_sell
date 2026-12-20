# client

基于 Spring Cloud Netflix Eureka 的服务客户端模块，作为微服务接入注册中心，实现服务注册与发现。

## 技术栈

- Java 8
- Spring Boot 2.4.2
- Spring Cloud 2020.0.6
- Spring Cloud Starter Netflix Eureka Client

## 项目结构

```text
client
├── pom.xml
└── src
    ├── main
    │   ├── java
    │   │   └── com/imooc/client
    │   │       └── ClientApplication.java   # 启动类
    │   └── resources
    │       └── application.yml              # Eureka 客户端配置
    └── test
        └── java
            └── com/imooc/client
                └── ClientApplicationTests.java
```

## 构建与运行

环境要求：JDK 8、Maven 3.x，以及已启动的 Eureka 服务端（默认 `http://localhost:8761`）。

```bash
# 编译
mvn clean compile

# 打包
mvn clean package

# 运行
mvn spring-boot:run
```

## 说明

- 引入 `spring-cloud-starter-netflix-eureka-client` 依赖，类路径存在该 starter 时客户端会自动向 Eureka 注册。
- 配置位于 `src/main/resources/application.yml`，注册中心地址为 `http://localhost:8761/eureka/`。
- 启动前请先启动 `eurkea` 模块；客户端默认监听 `8080` 端口。
- 已配置 `spring.application.name: client`，注册到 Eureka 的服务名为 `client`。
- 已缩短心跳间隔与租约过期时间（`lease-renewal-interval-in-seconds: 5`、`lease-expiration-duration-in-seconds: 15`），便于本地开发快速感知实例下线（仅建议开发环境使用）。
- `pom.xml` 中 `spring-boot-maven-plugin` 配置了 `<skip>true</skip>`，命令行执行 `mvn spring-boot:run` 会被跳过；可在 IDEA 中直接运行 `ClientApplication`，或移除该配置（临时覆盖可加 `-Dspring-boot.run.skip=false`）。
