package com.imooc.apigateway.util;

import org.springframework.http.HttpCookie;
import org.springframework.web.server.ServerWebExchange;

/**
 * 网关 Cookie 读取工具（Reactive 版，对应课程中基于 HttpServletRequest 的 CookieUtil.get）。
 */
public class CookieUtil {

    /**
     * 从请求中获取指定名称的 Cookie 值，不存在时返回 null。
     */
    public static String get(ServerWebExchange exchange, String name) {
        HttpCookie cookie = exchange.getRequest().getCookies().getFirst(name);
        return cookie == null ? null : cookie.getValue();
    }
}
