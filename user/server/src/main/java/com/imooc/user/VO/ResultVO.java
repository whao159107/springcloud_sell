package com.imooc.user.VO;

import lombok.Data;

/**
 * 统一响应对象。
 */
@Data
public class ResultVO<T> {

    private Integer code;

    private String msg;

    private T data;
}
