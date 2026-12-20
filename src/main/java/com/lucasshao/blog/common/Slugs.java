package com.lucasshao.blog.common;

import java.util.regex.Pattern;

public final class Slugs {

    public static final Pattern PATTERN = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");

    private Slugs() {
    }

    public static boolean isValid(String slug) {
        return slug != null && slug.length() >= 1 && slug.length() <= 100 && PATTERN.matcher(slug).matches();
    }

    public static void requireValid(String slug, String field) {
        if (!isValid(slug)) {
            throw BusinessException.validation(
                    "slug 格式无效",
                    java.util.List.of(new ApiResponse.FieldError(field, "slug 仅允许小写字母、数字和连字符，长度 1-100，且不能以连字符开头、结尾或连续出现"))
            );
        }
    }
}
