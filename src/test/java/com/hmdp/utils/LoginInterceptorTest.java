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
    }

    @Test
    void preHandle_shouldRejectUnauthenticatedWriteRequestsOnPublicReadPaths() throws Exception {
        assertUnauthorized("POST", "/shop");
        assertUnauthorized("PUT", "/shop");
        assertUnauthorized("DELETE", "/shop/1");
        assertUnauthorized("POST", "/voucher");
        assertUnauthorized("POST", "/voucher/seckill");
        assertUnauthorized("PUT", "/shop-type/list");
    }

    @Test
    void preHandle_shouldRejectUnauthenticatedUploadAndVoucherOrderRequests() throws Exception {
        assertUnauthorized("POST", "/upload/blog");
        assertUnauthorized("GET", "/upload/blog/delete");
        assertUnauthorized("POST", "/voucher-order/seckill/1");
        assertUnauthorized("GET", "/voucher-order/1");
        assertUnauthorized("PUT", "/user/password");
        assertUnauthorized("POST", "/user/code/me");
        assertUnauthorized("GET", "/user/sign/status");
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
