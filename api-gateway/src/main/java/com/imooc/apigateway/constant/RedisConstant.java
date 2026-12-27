package com.imooc.apigateway.constant;

/**
 * Redis 相关常量（与 user 服务登录时写入的 key 模板保持一致）。
 */
public interface RedisConstant {

    /**
     * token 在 Redis 中的 key 模板：token_{UUID} -> openid。
     */
    String TOKEN_TEMPLATE = "token_%s";
}
