package com.imooc.apigateway.constant;

/**
 * Cookie 相关常量（与 user 服务 LoginController 写入的 Cookie 名称保持一致）。
 */
public interface CookieConstant {

    String TOKEN = "token";

    String OPENID = "openid";

    /**
     * 过期时间（单位：秒）。
     */
    Integer expire = 7200;
}
