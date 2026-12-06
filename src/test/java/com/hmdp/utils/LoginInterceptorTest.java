package com.hmdp.utils;

import com.hmdp.dto.UserDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class LoginInterceptorTest {

    private LoginInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new LoginInterceptor();
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void preHandle_shouldAllowUnauthenticatedGetForPublicReadEndpoints() throws Exception {
        assertAllowed("GET", "/shop/1");
        assertAllowed("GET", "/shop/of/type");
        assertAllowed("GET", "/shop/of/name");
        assertAllowed("GET", "/shop-type/list");
        assertAllowed("GET", "/voucher/list/1");
        assertAllowed("GET", "/voucher/drops");
        assertAllowed("GET", "/home");
        assertAllowed("GET", "/system/now");
        assertAllowed("GET", "/banner/list");
        assertAllowed("GET", "/search");
        assertAllowed("GET", "/blog/15");
        assertAllowed("GET", "/blog/likes/15");
        assertAllowed("GET", "/blog/of/user");
        assertAllowed("GET", "/blog/of/shop");
        assertAllowed("GET", "/blog-comments/of/blog");
        assertAllowed("GET", "/user/15");
        assertAllowed("GET", "/user/info/15");
        assertAllowed("GET", "/follow/or/not/15");
        assertAllowed("GET", "/follow/fans/15");
        assertAllowed("GET", "/follow/followees/15");
    }

    @Test
    void preHandle_shouldRejectUnauthenticatedWriteRequestsOnPublicReadPaths() throws Exception {
        assertUnauthorized("POST", "/shop");
        assertUnauthorized("PUT", "/shop");
        assertUnauthorized("DELETE", "/shop/1");
        assertUnauthorized("POST", "/voucher");
        assertUnauthorized("POST", "/voucher/seckill");
        assertUnauthorized("PUT", "/shop-type/list");
        assertUnauthorized("POST", "/blog");
        assertUnauthorized("PUT", "/blog/like/15");
        assertUnauthorized("PUT", "/follow/15/true");
    }

    @Test
    void preHandle_shouldRejectUnauthenticatedUploadVoucherOrderAndPrivateUserEndpoints() throws Exception {
        assertUnauthorized("POST", "/upload/blog");
        assertUnauthorized("GET", "/upload/blog/delete");
        assertUnauthorized("POST", "/voucher-order/seckill/1");
        assertUnauthorized("GET", "/voucher-order/1");
        assertUnauthorized("PUT", "/user/password");
        assertUnauthorized("POST", "/user/code/me");
        assertUnauthorized("GET", "/user/sign/status");
        // 验证 {id:[0-9]+} 正则约束不会误放行单段私有路径 /user/me 及双段私有路径 /blog/of/me、/blog/of/follow
        assertUnauthorized("GET", "/user/me");
        assertUnauthorized("GET", "/blog/of/me");
        assertUnauthorized("GET", "/blog/of/follow");
        // O5 互动消息接口必须登录访问
        assertUnauthorized("GET", "/notification/unread-count");
        assertUnauthorized("GET", "/notification/list");
        assertUnauthorized("PUT", "/notification/read-all");
    }

    @Test
    void preHandle_shouldAllowAuthenticatedRequestsForAllMethods() throws Exception {
        UserDTO user = new UserDTO();
        user.setId(1L);
        UserHolder.saveUser(user);

        assertAllowed("POST", "/shop");
        assertAllowed("PUT", "/shop");
        assertAllowed("POST", "/upload/blog");
        assertAllowed("GET", "/upload/blog/delete");
        assertAllowed("POST", "/voucher-order/seckill/1");
        assertAllowed("PUT", "/user/password");
        assertAllowed("GET", "/user/me");
        assertAllowed("GET", "/blog/of/me");
    }

    private void assertAllowed(String method, String uri) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean result = interceptor.preHandle(request, response, new Object());
        assertTrue(result, "Expected allowed for " + method + " " + uri);
        assertNotEquals(401, response.getStatus());
    }

    private void assertUnauthorized(String method, String uri) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean result = interceptor.preHandle(request, response, new Object());
        assertFalse(result, "Expected rejected for " + method + " " + uri);
        assertEquals(401, response.getStatus());
    }
}
