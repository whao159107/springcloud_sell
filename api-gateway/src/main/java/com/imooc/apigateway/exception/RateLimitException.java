package com.imooc.apigateway.exception;

/**
 * 限流异常：当令牌桶获取令牌失败时抛出（对应课程 9-2）。
 */
public class RateLimitException extends RuntimeException {

    public RateLimitException() {
        super("请求过于频繁，已被限流");
    }
}
