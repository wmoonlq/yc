package com.yc.studio.auth;

import com.yc.studio.common.ApiException;
import com.yc.studio.config.YcProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository users;
    private final PasswordHasher hasher;
    private final YcProperties props;

    @Transactional
    public AppUser register(String username, String rawPassword, String displayName) {
        if (!props.getAuth().isAllowRegister()) {
            throw ApiException.forbidden("REGISTER_DISABLED", "当前未开放注册，请联系管理员");
        }
        validateUsername(username);
        validatePassword(rawPassword);
        if (users.existsByUsername(username)) {
            throw ApiException.validation("username", "用户名已被占用");
        }
        AppUser user = new AppUser();
        user.setUsername(username);
        user.setPasswordHash(hasher.hash(rawPassword));
        user.setDisplayName(displayName == null || displayName.isBlank() ? username : displayName);
        user.setRole("USER");
        user.setStatus("ACTIVE");
        user.setDailyQuotaMp(props.getQuota().getDefaultDailyMp());
        user.setMonthlyQuotaMp(props.getQuota().getDefaultMonthlyMp());
        return users.save(user);
    }

    public AppUser login(String username, String rawPassword) {
        AppUser user = users.findByUsername(username)
                .orElseThrow(() -> ApiException.auth("BAD_CREDENTIALS", "用户名或密码错误"));
        if (!hasher.matches(rawPassword, user.getPasswordHash())) {
            throw ApiException.auth("BAD_CREDENTIALS", "用户名或密码错误");
        }
        if (!user.isActive()) {
            throw ApiException.forbidden("USER_DISABLED", "账号已停用");
        }
        return user;
    }

    public String issueToken(AppUser user) {
        long exp = Instant.now().plus(Duration.ofHours(props.getAuth().getSessionTtlHours())).toEpochMilli();
        String payload = user.getId() + ":" + exp;
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encoded + "." + sign(encoded);
    }

    public Long parseToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        int dot = token.lastIndexOf('.');
        if (dot <= 0) {
            return null;
        }
        String encoded = token.substring(0, dot);
        String sig = token.substring(dot + 1);
        if (!constantTimeEquals(sign(encoded), sig)) {
            return null;
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            String[] parts = payload.split(":");
            if (parts.length != 2) {
                return null;
            }
            long userId = Long.parseLong(parts[0]);
            long exp = Long.parseLong(parts[1]);
            if (Instant.now().toEpochMilli() > exp) {
                return null;
            }
            return userId;
        } catch (Exception e) {
            return null;
        }
    }

    public AppUser requireUser(Long id) {
        return users.findById(id).orElseThrow(() -> ApiException.unauthorized("会话已失效"));
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(props.getAuth().getSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("token sign failed", e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= a.charAt(i) ^ b.charAt(i);
        }
        return diff == 0;
    }

    private static void validateUsername(String username) {
        if (username == null || !username.matches("[a-zA-Z0-9_]{3,32}")) {
            throw ApiException.validation("username", "用户名为 3-32 位字母、数字或下划线");
        }
    }

    private static void validatePassword(String password) {
        if (password == null || password.length() < 6 || password.length() > 64) {
            throw ApiException.validation("password", "密码长度需在 6-64 位之间");
        }
    }
}
