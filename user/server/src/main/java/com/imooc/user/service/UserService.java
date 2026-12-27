package com.imooc.user.service;

import com.imooc.user.dataobject.UserInfo;

public interface UserService {

    /**
     * 通过 openid 来查询用户信息。
     */
    UserInfo findByOpenid(String openid);
}
