package com.imooc.user.enums;

import lombok.Getter;

/**
 * 用户角色：与 user_info.role 字段对应（1 买家，2 卖家）。
 */
@Getter
public enum RoleEnum {

    BUYER(1, "买家"),

    SELLER(2, "卖家"),

    ;

    private Integer code;

    private String message;

    RoleEnum(Integer code, String message) {
        this.code = code;
        this.message = message;
    }
}
