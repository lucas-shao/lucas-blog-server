package com.lucasshao.blog.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.ALWAYS)
public class ApiResponse<T> {

    private String code;
    private String message;
    private T data;
    private String requestId;

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<FieldError> errors;

    public ApiResponse() {
    }

    public ApiResponse(String code, String message, T data, String requestId, List<FieldError> errors) {
        this.code = code;
        this.message = message;
        this.data = data;
        this.requestId = requestId;
        this.errors = errors;
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "OK", data, RequestIdHolder.get(), null);
    }

    public static <T> ApiResponse<T> created(T data) {
        return new ApiResponse<>("OK", "OK", data, RequestIdHolder.get(), null);
    }

    public static ApiResponse<Void> ok() {
        return ok(null);
    }

    public static <T> ApiResponse<T> error(String code, String message, List<FieldError> errors) {
        return new ApiResponse<>(code, message, null, RequestIdHolder.get(), errors);
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public List<FieldError> getErrors() {
        return errors;
    }

    public void setErrors(List<FieldError> errors) {
        this.errors = errors;
    }

    public record FieldError(String field, String message) {
    }
}
