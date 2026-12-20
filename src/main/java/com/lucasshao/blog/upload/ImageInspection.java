package com.lucasshao.blog.upload;

public record ImageInspection(String mimeType, String extension, int width, int height, long size) {
}
