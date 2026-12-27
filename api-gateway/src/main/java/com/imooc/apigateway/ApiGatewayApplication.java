package com.imooc.apigateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 网关启动类。
 *
 * <p>课程中 api-gateway 使用 {@code @EnableZuulProxy} 开启 Zuul 代理；
 * 本项目基于 Spring Cloud 2020.0.6（已移除 Netflix Zuul），
 * 引入 spring-cloud-starter-gateway 后由自动配置完成路由与过滤器装配，无需额外注解。</p>
 */
@SpringBootApplication
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
