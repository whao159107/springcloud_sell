package com.imooc.apigateway.filter;

import com.imooc.apigateway.constant.CookieConstant;
import com.imooc.apigateway.constant.RedisConstant;
import com.imooc.apigateway.util.CookieUtil;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 卖家鉴权过滤器（对应课程 9-8 拆分出的 AuthSellerFilter）。
 *
 * <p>只对 /order/finish 生效：要求 Cookie 中有非空的 token，且 Redis 中 token_{token} 的值非空；
 * 其他路径直接放行。</p>
 */
@Component
public class AuthSellerFilter implements GlobalFilter, Ordered {

    private static final String ORDER_FINISH_URI = "/order/finish";

    private final ReactiveStringRedisTemplate redisTemplate;

    public AuthSellerFilter(ReactiveStringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 等价于 Zuul 的 shouldFilter()：仅 /order/finish 需要卖家校验
        if (!ORDER_FINISH_URI.equals(exchange.getRequest().getURI().getPath())) {
            return chain.filter(exchange);
        }

        String token = CookieUtil.get(exchange, CookieConstant.TOKEN);
        if (!StringUtils.hasText(token)) {
            return unauthorized(exchange);
        }
        return redisTemplate.opsForValue()
                .get(String.format(RedisConstant.TOKEN_TEMPLATE, token))
                .defaultIfEmpty("")
                .flatMap(value -> StringUtils.hasText(value) ? chain.filter(exchange) : unauthorized(exchange));
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 11;
    }
}
