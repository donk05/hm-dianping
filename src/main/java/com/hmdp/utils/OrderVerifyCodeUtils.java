package com.hmdp.utils;

import cn.hutool.core.util.StrUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * 基于 HMAC-SHA256(orderId:userId, secret) 派生 8 位大写十六进制电子核销码（无需修改订单表结构）。
 */
@Component
public class OrderVerifyCodeUtils {

    private static final String HMAC_ALGO = "HmacSHA256";
    private static final char[] HEX_ARRAY = "0123456789ABCDEF".toCharArray();

    @Value("${hmdp.order.verify-secret:corner-hmdp-verify-hmac-secret-2026}")
    private String verifySecret = "corner-hmdp-verify-hmac-secret-2026";

    public String generateVerifyCode(Long orderId, Long userId) {
        if (orderId == null || userId == null) {
            throw new IllegalArgumentException("orderId and userId must not be null");
        }
        String payload = orderId + ":" + userId;
        String secret = StrUtil.isBlank(verifySecret) ? "corner-hmdp-verify-hmac-secret-2026" : verifySecret;
        try {
            Mac mac = Mac.getInstance(HMAC_ALGO);
            SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGO);
            mac.init(keySpec);
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            // 截取前 4 字节（8 位大写 Hex），兼具高熵防猜与门店手工输入友好性
            char[] chars = new char[8];
            for (int i = 0; i < 4; i++) {
                int v = digest[i] & 0xFF;
                chars[i * 2] = HEX_ARRAY[v >>> 4];
                chars[i * 2 + 1] = HEX_ARRAY[v & 0x0F];
            }
            return new String(chars);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 verify code", e);
        }
    }

    public boolean matches(Long orderId, Long userId, String inputCode) {
        if (StrUtil.isBlank(inputCode) || orderId == null || userId == null) {
            return false;
        }
        String normalized = inputCode.replace(" ", "").replace("·", "").replace("-", "").trim();
        String expected = generateVerifyCode(orderId, userId);
        return expected.equalsIgnoreCase(normalized);
    }
}
