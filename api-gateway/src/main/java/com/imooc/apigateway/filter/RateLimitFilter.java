package com.imooc.apigateway.filter;

import com.google.common.util.concurrent.RateLimiter;
import com.imooc.apigateway.exception.RateLimitException;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 限流过滤器：在请求转发之前，通过 Guava RateLimiter 令牌桶限流（对应课程 9-2 的 RateLimitFilter）。
 *
 * <p>课程中继承 ZuulFilter，filterType 为 PRE_TYPE，filterOrder 为
 * {@code SERVLET_DETECTION_FILTER_ORDER - 1}，在路由转发前执行；
 * Gateway 中使用 GlobalFilter，getOrder 设置在路由过滤器之前。</p>
 */
@Component
public class RateLimitFilter implements GlobalFilter, Ordered {

    /**
     * 每秒生成 100 个令牌（单机限流）。
     */
    private static final RateLimiter RATE_LIMITER = RateLimiter.create(100);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!RATE_LIMITER.tryAcquire()) {
            throw new RateLimitException();
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }
}
