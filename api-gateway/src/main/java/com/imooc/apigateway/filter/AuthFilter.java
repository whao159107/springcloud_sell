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
 * 鉴权过滤器（对应课程 9-7/9-8 的 AuthFilter）。
 *
 * <p>权限规则：</p>
 * <ul>
 *     <li>/order/create 只能买家访问（cookie 里有 openid）；</li>
 *     <li>/order/finish 只能卖家访问（cookie 里有 token，并且对应的 redis 中有值）；</li>
 *     <li>/product/list 都可访问。</li>
 * </ul>
 *
 * <p>课程中从 HttpServletRequest 读取 Cookie 并用 StringRedisTemplate 同步查询；
 * 本项目基于 WebFlux，使用 ServerWebExchange 读取 Cookie，并用 ReactiveStringRedisTemplate 非阻塞查询 Redis。</p>
 */
@Component
public class AuthFilter implements GlobalFilter, Ordered {

    private final ReactiveStringRedisTemplate redisTemplate;

    public AuthFilter(ReactiveStringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String uri = exchange.getRequest().getURI().getPath();

        // /order/create 只能买家访问（cookie 里有 openid）
        if ("/order/create".equals(uri)) {
            String openid = CookieUtil.get(exchange, CookieConstant.OPENID);
            if (!StringUtils.hasText(openid)) {
                return unauthorized(exchange);
            }
        }

        // /order/finish 只能卖家访问（cookie 里有 token，并且对应的 redis 中有值）
        if ("/order/finish".equals(uri)) {
            String token = CookieUtil.get(exchange, CookieConstant.TOKEN);
            if (!StringUtils.hasText(token)) {
                return unauthorized(exchange);
            }
            return redisTemplate.opsForValue()
                    .get(String.format(RedisConstant.TOKEN_TEMPLATE, token))
                    .defaultIfEmpty("")
                    .flatMap(value -> StringUtils.hasText(value) ? chain.filter(exchange) : unauthorized(exchange));
        }

        // /product/list 都可访问，其他请求直接放行
        return chain.filter(exchange);
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
