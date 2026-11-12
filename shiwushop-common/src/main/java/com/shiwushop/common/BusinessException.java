package com.shiwushop.common;

import lombok.Getter;

@Getter
public class BusinessException extends RuntimeException {
    /** 业务异常对应的响应状态码。 */
    private final int code;
    /** 业务异常附带的错误详情。 */
    private final transient Object data;

    public BusinessException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.data = null;
    }

    public BusinessException(int code, String message) {
        this(code, message, null);
    }

    public BusinessException(int code, String message, Object data, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.data = data;
    }
}
