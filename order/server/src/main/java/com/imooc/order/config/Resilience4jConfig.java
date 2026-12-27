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
 * Resilience4j 容错配置（对应课程 10-3 超时设置 + 10-4 断路器模式配置）。
 *
 * <p>课程中通过 {@code @HystrixProperty} 配置：
 * timeoutInMilliseconds=3000、circuitBreaker.enabled=true、
 * requestVolumeThreshold=10、sleepWindowInMilliseconds=10000、errorThresholdPercentage=60；
 * 本项目使用 TimeLimiterConfig 与 CircuitBreakerConfig 完成等价配置。</p>
 */
@Configuration
public class Resilience4jConfig {

    @Bean
    public Customizer<Resilience4JCircuitBreakerFactory> defaultCustomizer() {
        return factory -> factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                .timeLimiterConfig(TimeLimiterConfig.custom()
                        // 默认超时 1000ms；getProductInfoList 保持 1000ms 以便验证超时触发熔断
                        .timeoutDuration(Duration.ofMillis(1000))
                        .build())
                .circuitBreakerConfig(CircuitBreakerConfig.custom()
                        // 错误百分比阈值 60%
                        .failureRateThreshold(60)
                        // 统计窗口与最少请求数（对应 requestVolumeThreshold = 10）
                        .slidingWindowSize(10)
                        .minimumNumberOfCalls(10)
                        // 熔断打开后休眠 10 秒再进入半开状态（对应 sleepWindowInMilliseconds = 10000）
                        .waitDurationInOpenState(Duration.ofSeconds(10))
                        // 半开状态允许的探测请求数
                        .permittedNumberOfCallsInHalfOpenState(5)
                        .build())
                .build());
    }
}
