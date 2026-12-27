package com.imooc.apigateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

/**
 * 跨域配置（对应课程 9-9 网关层 CorsFilter）。
 *
 * <p>课程基于 Servlet 栈返回 {@code org.springframework.web.filter.CorsFilter}；
 * 本项目网关基于 WebFlux，使用等价的 {@link CorsWebFilter} 与
 * {@code org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource}。</p>
 */
@Configuration
public class CorsConfig {

    @Bean
    public CorsWebFilter corsWebFilter() {
        final UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        final CorsConfiguration config = new CorsConfiguration();

        config.setAllowCredentials(true);
        // Spring 5.3 起 allowCredentials=true 时 allowedOrigins 不能为 "*"，用 originPatterns 匹配所有来源
        config.addAllowedOriginPattern("*");
        config.addAllowedHeader("*");
        config.addAllowedMethod("*");
        config.setMaxAge(300L);

        source.registerCorsConfiguration("/**", config);
        return new CorsWebFilter(source);
    }
}
