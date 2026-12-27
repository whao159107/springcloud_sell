package com.imooc.user.dataobject;

import lombok.Data;

import javax.persistence.Entity;
import javax.persistence.Id;
import java.util.Date;

/**
 * 用户信息实体，对应数据库表 user_info。
 * role：1 买家，2 卖家。
 */
@Data
@Entity
public class UserInfo {

    @Id
    private String id;

    private String username;

    private String password;

    /**
     * 微信 openid。
     */
    private String openid;

    /**
     * 角色：1 买家，2 卖家。
     */
    private Integer role;

    private Date createTime;

    private Date updateTime;
}
