package com.imooc.user.constant;

/**
 * Redis 相关常量。
 */
public interface RedisConstant {

    /**
     * token 在 Redis 中的 key 模板：token_{UUID} -> openid。
     */
    String TOKEN_TEMPLATE = "token_%s";
}
