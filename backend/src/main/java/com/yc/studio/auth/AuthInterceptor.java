package com.yc.studio.auth;

import com.yc.studio.common.ApiException;
import com.yc.studio.common.Current;
import com.yc.studio.config.YcProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final AuthService authService;
    private final YcProperties props;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        Long userId = authService.parseToken(readToken(request));
        if (userId == null) {
            throw ApiException.unauthorized("未登录或会话已过期");
        }
        AppUser user = authService.requireUser(userId);
        if (!user.isActive()) {
            throw ApiException.forbidden("USER_DISABLED", "账号已停用");
        }
        request.setAttribute(Current.ATTR_USER_ID, user.getId());
        request.setAttribute(Current.ATTR_ROLE, user.getRole());
        request.setAttribute(Current.ATTR_USERNAME, user.getUsername());
        return true;
    }

    private String readToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (props.getAuth().getCookieName().equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
