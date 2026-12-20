package com.lucasshao.blog.common;

import java.util.List;

public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;
    private final List<ApiResponse.FieldError> errors;

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public BusinessException(ErrorCode errorCode, String message, List<ApiResponse.FieldError> errors) {
        super(message);
        this.errorCode = errorCode;
        this.errors = errors;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public List<ApiResponse.FieldError> getErrors() {
        return errors;
    }

    public static BusinessException validation(String message) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }

    public static BusinessException validation(String message, List<ApiResponse.FieldError> errors) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, message, errors);
    }

    public static BusinessException notFound(String message) {
        return new BusinessException(ErrorCode.NOT_FOUND, message);
    }

    public static BusinessException slugConflict(String message) {
        return new BusinessException(ErrorCode.SLUG_CONFLICT, message);
    }

    public static BusinessException resourceInUse(String message) {
        return new BusinessException(ErrorCode.RESOURCE_IN_USE, message);
    }

    public static BusinessException invalidState(String message) {
        return new BusinessException(ErrorCode.INVALID_STATE, message);
    }
}
