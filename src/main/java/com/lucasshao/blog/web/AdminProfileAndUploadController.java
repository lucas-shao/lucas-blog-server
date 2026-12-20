package com.lucasshao.blog.web;

import com.lucasshao.blog.common.ApiResponse;
import com.lucasshao.blog.service.ProfileService;
import com.lucasshao.blog.service.UploadService;
import com.lucasshao.blog.web.dto.Dtos;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminProfileAndUploadController {

    private final ProfileService profileService;
    private final UploadService uploadService;

    public AdminProfileAndUploadController(ProfileService profileService, UploadService uploadService) {
        this.profileService = profileService;
        this.uploadService = uploadService;
    }

    @GetMapping("/profile")
    public ApiResponse<Dtos.ProfileResponse> profile() {
        return ApiResponse.ok(profileService.adminProfile());
    }

    @PutMapping("/profile")
    public ApiResponse<Dtos.ProfileResponse> updateProfile(@Valid @RequestBody Dtos.ProfileWriteRequest request) {
        return ApiResponse.ok(profileService.update(request));
    }

    @PostMapping(value = "/uploads/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Dtos.UploadResponse> upload(@RequestPart("file") MultipartFile file) {
        return ApiResponse.ok(uploadService.upload(file));
    }
}
