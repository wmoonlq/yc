package com.yc.studio.auth;

import com.yc.studio.config.YcProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthTokenTest {

    private final PasswordHasher hasher = new PasswordHasher();

    private AuthService service() {
        YcProperties props = new YcProperties();
        props.getAuth().setSecret("unit-test-secret-0123456789abcdef");
        props.getAuth().setSessionTtlHours(1);
        return new AuthService(null, hasher, props);
    }

    @Test
    void hashIsSaltedAndVerifiable() {
        String h1 = hasher.hash("secret123");
        String h2 = hasher.hash("secret123");
        assertThat(h1).isNotEqualTo(h2);
        assertThat(hasher.matches("secret123", h1)).isTrue();
        assertThat(hasher.matches("wrong", h1)).isFalse();
    }

    @Test
    void tokenRoundTrip() {
        AppUser user = new AppUser();
        user.setId(42L);
        AuthService svc = service();
        String token = svc.issueToken(user);
        assertThat(svc.parseToken(token)).isEqualTo(42L);
    }

    @Test
    void tamperedTokenIsRejected() {
        AppUser user = new AppUser();
        user.setId(42L);
        AuthService svc = service();
        String token = svc.issueToken(user);
        assertThat(svc.parseToken(token + "x")).isNull();
        assertThat(svc.parseToken(null)).isNull();
        assertThat(svc.parseToken("garbage")).isNull();
    }

    @Test
    void tokenSignedWithDifferentSecretIsRejected() {
        AppUser user = new AppUser();
        user.setId(7L);
        String token = service().issueToken(user);

        YcProperties other = new YcProperties();
        other.getAuth().setSecret("another-secret-0123456789abcdef");
        AuthService otherService = new AuthService(null, hasher, other);

        assertThat(otherService.parseToken(token)).isNull();
    }
}
