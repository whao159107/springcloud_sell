package com.imooc.apigateway.filter;

import com.imooc.apigateway.constant.CookieConstant;
import com.imooc.apigateway.util.CookieUtil;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 买家鉴权过滤器（对应课程 9-8 拆分出的 AuthBuyerFilter）。
 *
 * <p>只对 /order/create 生效：要求 Cookie 中有非空的 openid；其他路径直接放行。</p>
 */
@Component
public class AuthBuyerFilter implements GlobalFilter, Ordered {

    private static final String ORDER_CREATE_URI = "/order/create";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 等价于 Zuul 的 shouldFilter()：仅 /order/create 需要买家校验
        if (!ORDER_CREATE_URI.equals(exchange.getRequest().getURI().getPath())) {
            return chain.filter(exchange);
        }

        String openid = CookieUtil.get(exchange, CookieConstant.OPENID);
        if (!StringUtils.hasText(openid)) {
            return unauthorized(exchange);
        }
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
