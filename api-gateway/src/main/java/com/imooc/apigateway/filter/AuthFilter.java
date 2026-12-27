package com.imooc.apigateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 鉴权过滤器骨架（对应课程 9-3 的 AuthFilter）。
 *
 * <p>权限规则：</p>
 * <ul>
 *     <li>/order/create 只能买家访问；</li>
 *     <li>/order/finish 只能卖家访问；</li>
 *     <li>/product/list 都可访问。</li>
 * </ul>
 *
 * <p>课程中继承 ZuulFilter，filterType 为 PRE_TYPE，filterOrder 为 PRE_DECORATION_FILTER_ORDER - 1。
 * 本分支先建立过滤器骨架与权限规则说明，具体校验逻辑在 9-7、9-8 中完善（结合 Cookie、Redis 与用户服务）。</p>
 */
@Component
public class AuthFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // TODO 9-7/9-8：根据 Cookie 与 Redis 中的登录信息校验接口访问权限
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
