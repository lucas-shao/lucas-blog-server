package com.lucasshao.blog.common;

public final class RequestIdHolder {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private RequestIdHolder() {
    }

    public static void set(String requestId) {
        HOLDER.set(requestId);
    }

    public static String get() {
        String value = HOLDER.get();
        return value == null ? "" : value;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
