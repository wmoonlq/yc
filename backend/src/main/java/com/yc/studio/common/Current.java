package com.yc.studio.common;

import jakarta.servlet.http.HttpServletRequest;

public final class Current {

    public static final String ATTR_USER_ID = "yc.userId";
    public static final String ATTR_ROLE = "yc.role";
    public static final String ATTR_USERNAME = "yc.username";

    private Current() {
    }

    public static Long userId(HttpServletRequest request) {
        Object v = request.getAttribute(ATTR_USER_ID);
        if (v == null) {
            throw ApiException.unauthorized("未登录");
        }
        return (Long) v;
    }

    public static String role(HttpServletRequest request) {
        return (String) request.getAttribute(ATTR_ROLE);
    }

    public static boolean isAdmin(HttpServletRequest request) {
        return "ADMIN".equals(role(request));
    }
}
