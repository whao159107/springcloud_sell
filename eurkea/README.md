# eurkea

基于 Spring Cloud Netflix Eureka 的服务注册中心模块，用于为微服务架构提供服务注册与发现能力。

## 技术栈

- Java 8
- Spring Boot 2.4.2
- Spring Cloud 2020.0.6
- Spring Cloud Starter Netflix Eureka Server

## 项目结构

```text
eurkea
├── pom.xml
└── src
    ├── main
    │   └── java
    │       └── com/imooc/eurkea
    │           └── EurkeaApplication.java   # 启动类
    └── test
        └── java
            └── com/imooc/eurkea
                └── EurkeaApplicationTests.java
```

## 构建与运行

环境要求：JDK 8、Maven 3.x。

```bash
# 编译
mvn clean compile

# 打包
mvn clean package

# 运行
mvn spring-boot:run
```

## 说明

- 默认引入 `spring-cloud-starter-netflix-eureka-server` 依赖。
- 启动类已添加 `@EnableEurekaServer`，服务监听 `8761` 端口，访问 `http://localhost:8761` 可查看 Eureka 控制台。
- 配置位于 `src/main/resources/application.yml`，已关闭向自身注册（`register-with-eureka: false`）。
- 已关闭自我保护模式（`enable-self-preservation: false`），并将剔除检查间隔缩短为 5 秒（`eviction-interval-timer-in-ms: 5000`），便于本地开发时及时剔除已停止的实例（仅建议开发环境使用）。
