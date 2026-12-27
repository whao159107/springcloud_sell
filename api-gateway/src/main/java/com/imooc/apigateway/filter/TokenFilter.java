package com.imooc.apigateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 前置过滤器：校验请求参数中的 token（对应课程 9-1 的 TokenFilter / Zuul PRE 过滤器）。
 *
 * <p>课程中通过 {@code ZuulFilter#filterType()} 返回 {@code PRE_TYPE}、order 为
 * {@code PRE_DECORATION_FILTER_ORDER - 1}；Spring Cloud Gateway 使用
 * {@link GlobalFilter} + {@link Ordered} 实现等价的“路由转发前执行”。</p>
 */
@Component
public class TokenFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 从请求参数中获取 token，也可以从 cookie、header 中获取
        String token = exchange.getRequest().getQueryParams().getFirst("token");
        if (!StringUtils.hasText(token)) {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        // 在路由转发之前执行；数值越小越靠前
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
