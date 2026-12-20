package com.lucasshao.blog.common;

public final class Pagination {

    private Pagination() {
    }

    public static int page(Integer page) {
        int value = page == null ? 1 : page;
        if (value < 1) {
            throw BusinessException.validation(
                    "分页参数无效",
                    java.util.List.of(new ApiResponse.FieldError("page", "page 必须大于等于 1"))
            );
        }
        return value;
    }

    public static int pageSize(Integer pageSize, int defaultSize) {
        int value = pageSize == null ? defaultSize : pageSize;
        if (value < 1 || value > 100) {
            throw BusinessException.validation(
                    "分页参数无效",
                    java.util.List.of(new ApiResponse.FieldError("pageSize", "pageSize 必须在 1 到 100 之间"))
            );
        }
        return value;
    }
}
