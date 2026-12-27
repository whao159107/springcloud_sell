package com.imooc.apigateway.filter;

import com.imooc.apigateway.config.IgnoredPathProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

/**
 * 忽略路径过滤器：命中 {@code gateway.ignored-patterns} 的请求直接返回 404，不转发到下游。
 */
@Component
public class IgnoredPathFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(IgnoredPathFilter.class);

    private final IgnoredPathProperties properties;

    private final PathPatternParser pathPatternParser = new PathPatternParser();

    public IgnoredPathFilter(IgnoredPathProperties properties) {
        this.properties = properties;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        for (String pattern : properties.getIgnoredPatterns()) {
            PathPattern pathPattern = pathPatternParser.parse(pattern);
            if (pathPattern.matches(PathContainer.parsePath(path))) {
                log.warn("请求路径【{}】命中忽略规则【{}】，网关拒绝转发", path, pattern);
                exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
                return exchange.getResponse().setComplete();
            }
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
