package com.imooc.order.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Resilience4j 容错配置（对应课程 10-3 ~ 10-5）。
 *
 * <p>10-5 使用配置项：超时时间不再写在代码中，而是从 YAML 的
 * {@code hystrix.command.default / getProductInfoList ... timeoutInMilliseconds}
 * 绑定到 {@link HystrixProperties} 后转换为 TimeLimiterConfig。</p>
 */
@Configuration
public class Resilience4jConfig {

    private final HystrixProperties hystrixProperties;

    public Resilience4jConfig(HystrixProperties hystrixProperties) {
        this.hystrixProperties = hystrixProperties;
    }

    @Bean
    public Customizer<Resilience4JCircuitBreakerFactory> defaultCustomizer() {
        return factory -> factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                .timeLimiterConfig(TimeLimiterConfig.custom()
                        .timeoutDuration(Duration.ofMillis(
                                hystrixProperties.resolveTimeoutInMilliseconds(id)))
                        .build())
                .circuitBreakerConfig(CircuitBreakerConfig.custom()
                        .failureRateThreshold(60)
                        .slidingWindowSize(10)
                        .minimumNumberOfCalls(10)
                        .waitDurationInOpenState(Duration.ofSeconds(10))
                        .permittedNumberOfCallsInHalfOpenState(5)
                        .build())
                .build());
    }
}
