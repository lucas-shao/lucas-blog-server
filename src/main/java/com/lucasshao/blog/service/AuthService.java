package com.lucasshao.blog.service;

import com.lucasshao.blog.common.BusinessException;
import com.lucasshao.blog.common.ErrorCode;
import com.lucasshao.blog.common.Times;
import com.lucasshao.blog.domain.AdminUser;
import com.lucasshao.blog.repo.AdminUserRepository;
import com.lucasshao.blog.security.LoginRateLimiter;
import com.lucasshao.blog.web.dto.Dtos;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final AdminUserRepository adminUserRepository;
    private final LoginRateLimiter loginRateLimiter;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    public AuthService(
            AuthenticationManager authenticationManager,
            AdminUserRepository adminUserRepository,
            LoginRateLimiter loginRateLimiter
    ) {
        this.authenticationManager = authenticationManager;
        this.adminUserRepository = adminUserRepository;
        this.loginRateLimiter = loginRateLimiter;
    }

    @Transactional
    public Dtos.AdminMeResponse login(Dtos.LoginRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        String clientIp = clientIp(httpRequest);
        if (loginRateLimiter.isLocked(clientIp)) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "登录失败次数过多，请稍后再试");
        }
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username(), request.password())
            );
            HttpSession existing = httpRequest.getSession(false);
            if (existing != null) {
                existing.invalidate();
            }
            HttpSession session = httpRequest.getSession(true);
            httpRequest.changeSessionId();
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            securityContextRepository.saveContext(context, httpRequest, httpResponse);
            loginRateLimiter.onSuccess(clientIp);
            AdminUser admin = adminUserRepository.findByUsername(authentication.getName())
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS, "账号或密码错误"));
            admin.setLastLoginAt(Times.nowLocal());
            admin.setUpdatedAt(Times.nowLocal());
            adminUserRepository.save(admin);
            return new Dtos.AdminMeResponse(admin.getId(), admin.getUsername(), Times.toOffset(admin.getLastLoginAt()));
        } catch (AuthenticationException ex) {
            loginRateLimiter.onFailure(clientIp);
            if (loginRateLimiter.isLocked(clientIp)) {
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "登录失败次数过多，请稍后再试");
            }
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "账号或密码错误");
        }
    }

    @Transactional(readOnly = true)
    public Dtos.AdminMeResponse me(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException(ErrorCode.UNAUTHENTICATED, "未登录或登录已失效");
        }
        AdminUser admin = adminUserRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHENTICATED, "未登录或登录已失效"));
        return new Dtos.AdminMeResponse(admin.getId(), admin.getUsername(), Times.toOffset(admin.getLastLoginAt()));
    }

    public void logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    private String clientIp(HttpServletRequest request) {
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }
}
