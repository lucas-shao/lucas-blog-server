package com.lucasshao.blog.upload;

import com.lucasshao.blog.common.BusinessException;
import com.lucasshao.blog.common.ErrorCode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class ImageValidator {

    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");
    private static final Set<String> ALLOWED_MIME = Set.of("image/jpeg", "image/png", "image/webp");

    public ImageInspection validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw BusinessException.validation("请选择要上传的图片");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE, "文件超过 5 MB 限制");
        }
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String extension = extensionOf(original);
        String declaredMime = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSIONS.contains(extension) || looksLikeSvg(original, declaredMime)) {
            throw unsupported();
        }
        if (!declaredMime.isBlank() && !ALLOWED_MIME.contains(declaredMime) && !"application/octet-stream".equals(declaredMime)) {
            throw unsupported();
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw unsupported();
        }
        if (bytes.length > MAX_BYTES) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE, "文件超过 5 MB 限制");
        }
        DetectedType detected = detect(bytes);
        if (detected == null) {
            throw unsupported();
        }
        if (!extensionMatches(extension, detected)) {
            throw unsupported();
        }
        if (!declaredMime.isBlank()
                && !"application/octet-stream".equals(declaredMime)
                && !declaredMime.equals(detected.mimeType)) {
            throw unsupported();
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
                throw unsupported();
            }
            return new ImageInspection(detected.mimeType, detected.storageExtension, image.getWidth(), image.getHeight(), bytes.length);
        } catch (IOException ex) {
            throw unsupported();
        }
    }

    private boolean looksLikeSvg(String filename, String mime) {
        String lowerName = filename.toLowerCase(Locale.ROOT);
        return lowerName.endsWith(".svg") || mime.contains("svg");
    }

    private String extensionOf(String filename) {
        int index = filename.lastIndexOf('.');
        if (index < 0 || index == filename.length() - 1) {
            return "";
        }
        return filename.substring(index + 1).toLowerCase(Locale.ROOT);
    }

    private boolean extensionMatches(String extension, DetectedType detected) {
        if (detected.mimeType.equals("image/jpeg")) {
            return extension.equals("jpg") || extension.equals("jpeg");
        }
        if (detected.mimeType.equals("image/png")) {
            return extension.equals("png");
        }
        return extension.equals("webp");
    }

    private DetectedType detect(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return new DetectedType("image/jpeg", "jpg");
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return new DetectedType("image/png", "png");
        }
        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return new DetectedType("image/webp", "webp");
        }
        return null;
    }

    private BusinessException unsupported() {
        return new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE, "仅支持 JPG、JPEG、PNG、WebP 图片");
    }

    private record DetectedType(String mimeType, String storageExtension) {
    }
}
