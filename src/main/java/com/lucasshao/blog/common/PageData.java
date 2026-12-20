package com.lucasshao.blog.common;

import java.util.List;

public record PageData<T>(List<T> items, int page, int pageSize, long total, int totalPages) {

    public static <T> PageData<T> of(List<T> items, int page, int pageSize, long total) {
        int totalPages = pageSize <= 0 ? 0 : (int) Math.ceil(total / (double) pageSize);
        return new PageData<>(items, page, pageSize, total, totalPages);
    }
}
