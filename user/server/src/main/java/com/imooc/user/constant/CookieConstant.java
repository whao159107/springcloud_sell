package com.imooc.user.constant;

/**
 * Cookie 相关常量。
 */
public interface CookieConstant {

    String TOKEN = "token";

    String OPENID = "openid";

    /**
     * 过期时间（单位：秒），2 小时。
     */
    Integer expire = 7200;
}
