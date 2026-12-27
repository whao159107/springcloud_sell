package com.imooc.order.config;

import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Resilience4j 超时配置（对应课程 10-3 的 @HystrixProperty 超时设置）。
 *
 * <p>课程中通过 {@code execution.isolation.thread.timeoutInMilliseconds} 设置超时时间；
 * 本项目使用 Spring Cloud CircuitBreaker 的 Customizer 配置 TimeLimiter：
 * 默认 1000ms，getProductInfoList 命令 3000ms。</p>
 */
@Configuration
public class Resilience4jConfig {

    @Bean
    public Customizer<Resilience4JCircuitBreakerFactory> defaultCustomizer() {
        return factory -> factory.configureDefault(id -> {
            long timeoutInMilliseconds = "getProductInfoList".equals(id) ? 3000L : 1000L;
            return new Resilience4JConfigBuilder(id)
                    .timeLimiterConfig(TimeLimiterConfig.custom()
                            .timeoutDuration(Duration.ofMillis(timeoutInMilliseconds))
                            .build())
                    .build();
        });
    }
}
