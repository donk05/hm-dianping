package com.hmdp.utils;

import cn.hutool.core.util.StrUtil;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class LoginInterceptor implements HandlerInterceptor {

    private static final List<String> PUBLIC_GET_PATTERNS = Collections.unmodifiableList(Arrays.asList(
            "/home",
            "/system/now",
            "/banner",
            "/banner/**",
            "/search",
            "/search/**",
            "/shop",
            "/shop/**",
            "/shop-type",
            "/shop-type/**",
            "/voucher",
            "/voucher/**",
            "/blog/hot",
            "/blog/{id:[0-9]+}",
            "/blog/likes/{id:[0-9]+}",
            "/blog/of/user",
            "/blog/of/shop",
            "/blog-comments/of/**",
            "/user/{id:[0-9]+}",
            "/user/info/{id:[0-9]+}",
            "/follow/or/not/{id:[0-9]+}",
            "/follow/fans/{id:[0-9]+}",
            "/follow/followees/{id:[0-9]+}",
            "/favorite/check"
    ));

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (UserHolder.getUser() != null) {
            return true;
        }
        if (isPublicGetRequest(request)) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }

    private boolean isPublicGetRequest(HttpServletRequest request) {
        if (request == null || !"GET".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        String path = resolvePath(request);
        if (StrUtil.isBlank(path)) {
            return false;
        }
        for (String pattern : PUBLIC_GET_PATTERNS) {
            if (pathMatcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private String resolvePath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        if (StrUtil.isNotBlank(servletPath)) {
            return servletPath;
        }
        return request.getRequestURI();
    }
}
