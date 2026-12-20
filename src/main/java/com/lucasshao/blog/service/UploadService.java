package com.lucasshao.blog.service;

import com.lucasshao.blog.common.BusinessException;
import com.lucasshao.blog.common.ErrorCode;
import com.lucasshao.blog.common.Ids;
import com.lucasshao.blog.config.BlogProperties;
import com.lucasshao.blog.upload.ImageInspection;
import com.lucasshao.blog.upload.ImageValidator;
import com.lucasshao.blog.web.dto.Dtos;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class UploadService {

    private final BlogProperties properties;
    private final ImageValidator imageValidator;

    public UploadService(BlogProperties properties, ImageValidator imageValidator) {
        this.properties = properties;
        this.imageValidator = imageValidator;
    }

    public Dtos.UploadResponse upload(MultipartFile file) {
        ImageInspection inspection = imageValidator.validate(file);
        LocalDate today = LocalDate.now(com.lucasshao.blog.common.Times.SHANGHAI);
        String filename = Ids.ulid() + "." + inspection.extension();
        Path directory = Path.of(properties.getUploadDir()).toAbsolutePath().normalize()
                .resolve(String.valueOf(today.getYear()))
                .resolve(String.format("%02d", today.getMonthValue()));
        try {
            Files.createDirectories(directory);
            Path target = directory.resolve(filename);
            file.transferTo(target);
            String base = properties.getPublicUploadBaseUrl();
            if (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            String url = base + "/" + today.getYear() + "/" + String.format("%02d", today.getMonthValue()) + "/" + filename;
            return new Dtos.UploadResponse(url, inspection.width(), inspection.height(), inspection.size(), inspection.mimeType());
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "文件保存失败");
        }
    }
}
