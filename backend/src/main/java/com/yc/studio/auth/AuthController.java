package com.yc.studio.auth;

import com.yc.studio.common.ApiException;
import com.yc.studio.common.Current;
import com.yc.studio.config.YcProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final UserRepository users;
    private final YcProperties props;

    public record RegisterReq(@NotBlank String username, @NotBlank String password, String displayName) {
    }

    public record LoginReq(@NotBlank String username, @NotBlank String password) {
    }

    public record UserView(Long id, String username, String displayName, String role, String status,
                           Long dailyQuotaMp, Long monthlyQuotaMp) {
        public static UserView of(AppUser u) {
            return new UserView(u.getId(), u.getUsername(), u.getDisplayName(), u.getRole(), u.getStatus(),
                    u.getDailyQuotaMp(), u.getMonthlyQuotaMp());
        }
    }

    @PostMapping("/register")
    public ResponseEntity<UserView> register(@RequestBody @Valid RegisterReq req) {
        AppUser user = authService.register(req.username(), req.password(), req.displayName());
        return ResponseEntity.status(201).body(UserView.of(user));
    }

    @PostMapping("/login")
    public ResponseEntity<UserView> login(@RequestBody @Valid LoginReq req, HttpServletResponse response) {
        AppUser user = authService.login(req.username(), req.password());
        String token = authService.issueToken(user);
        ResponseCookie cookie = ResponseCookie.from(props.getAuth().getCookieName(), token)
                .httpOnly(true)
                .path("/")
                .sameSite("Lax")
                .maxAge(Duration.ofHours(props.getAuth().getSessionTtlHours()))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return ResponseEntity.ok(UserView.of(user));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(props.getAuth().getCookieName(), "")
                .httpOnly(true)
                .path("/")
                .sameSite("Lax")
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public UserView me(HttpServletRequest request) {
        Long userId = Current.userId(request);
        AppUser user = users.findById(userId).orElseThrow(() -> ApiException.unauthorized("会话已失效"));
        return UserView.of(user);
    }
}
