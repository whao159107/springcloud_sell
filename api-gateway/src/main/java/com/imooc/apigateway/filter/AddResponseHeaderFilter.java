package com.imooc.apigateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * 后置过滤器：在响应返回给客户端前增加响应头 X-Foo（对应课程 9-1 的 addResponseHeaderFilter / Zuul POST 过滤器）。
 *
 * <p>课程中通过 {@code POST_TYPE}、order 为 {@code SEND_RESPONSE_FILTER_ORDER - 1} 在响应阶段写响应头；
 * Gateway 中没有单独的 POST 类型，利用 {@code chain.filter(exchange).then(...)} 在下游响应返回后执行逻辑。</p>
 */
@Component
public class AddResponseHeaderFilter implements GlobalFilter, Ordered {

    private static final String HEADER_NAME = "X-Foo";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return chain.filter(exchange).then(Mono.fromRunnable(() ->
                exchange.getResponse().getHeaders().set(HEADER_NAME, UUID.randomUUID().toString())));
    }

    @Override
    public int getOrder() {
        // 略早于 NettyRoutingFilter（LOWEST_PRECEDENCE），保证在响应写出前设置响应头
        return Ordered.LOWEST_PRECEDENCE - 1;
    }
}
