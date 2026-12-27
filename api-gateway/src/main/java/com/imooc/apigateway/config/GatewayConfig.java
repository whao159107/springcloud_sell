package com.imooc.apigateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 网关动态配置（对应课程 8-3 中的 ZuulConfig）。
 *
 * <p>课程里通过 {@code @ConfigurationProperties("zuul") + @RefreshScope} 重新创建 ZuulProperties，
 * 让配置中心的 zuul 路由/忽略规则在刷新后生效。</p>
 *
 * <p>Spring Cloud Gateway 的路由由 {@code GatewayProperties} 承载，配置刷新时会自动重新绑定；
 * 同时内置的 {@code RouteRefreshListener} 监听 {@code RefreshScopeRefreshedEvent} 并发布
 * {@code RefreshRoutesEvent} 清空路由缓存，因此路由无需自定义刷新 Bean。
 * 这里只对自定义的 {@link IgnoredPathProperties} 显式声明为刷新作用域 Bean。</p>
 */
@Configuration
public class GatewayConfig {

    @Bean
    @ConfigurationProperties("gateway")
    @RefreshScope
    public IgnoredPathProperties ignoredPathProperties() {
        return new IgnoredPathProperties();
    }
}
