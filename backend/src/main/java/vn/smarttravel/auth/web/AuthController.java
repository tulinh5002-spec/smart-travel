package vn.smarttravel.auth.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.smarttravel.auth.dto.AuthDtos.AuthResponse;
import vn.smarttravel.auth.dto.AuthDtos.GoogleLoginRequest;
import vn.smarttravel.auth.dto.AuthDtos.LoginRequest;
import vn.smarttravel.auth.dto.AuthDtos.RegisterRequest;
import vn.smarttravel.auth.dto.AuthDtos.UserDto;
import vn.smarttravel.auth.service.AuthService;
import vn.smarttravel.auth.service.AuthService.Session;
import vn.smarttravel.auth.service.GoogleIdTokenVerifier;
import vn.smarttravel.auth.service.TokenService;
import vn.smarttravel.common.error.ApiException;
import vn.smarttravel.common.security.RateLimiter;
import vn.smarttravel.common.security.RateLimiter.Rule;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private static final String COOKIE = "rt";
    private static final String COOKIE_PATH = "/api/v1/auth";

    private final AuthService auth;
    private final GoogleIdTokenVerifier googleTokens;
    private final TokenService tokens;
    private final RateLimiter limiter;
    private final List<String> allowedOrigins;
    private final boolean cookieSecure;

    public AuthController(AuthService auth, GoogleIdTokenVerifier googleTokens, TokenService tokens, RateLimiter limiter,
                          @Value("${app.cors-origins}") String origins,
                          @Value("${app.cookie-secure:true}") boolean cookieSecure) {
        this.auth = auth;
        this.googleTokens = googleTokens;
        this.tokens = tokens;
        this.limiter = limiter;
        this.allowedOrigins = Arrays.stream(origins.split(",")).map(AuthController::normalizeOrigin).toList();
        this.cookieSecure = cookieSecure;
    }

    @PostMapping("/auth/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest req, HttpServletRequest http) {
        limiter.consume(Rule.REGISTER, http.getRemoteAddr());
        return respond(HttpStatus.CREATED, auth.register(req.email(), req.password(), req.displayName()));
    }

    @PostMapping("/auth/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest req, HttpServletRequest http) {
        limiter.consume(Rule.LOGIN, http.getRemoteAddr());
        // Chống dò mật khẩu phân tán nhiều IP vào cùng một tài khoản: chỉ đếm lần đăng nhập SAI,
        // nên người dùng đăng nhập đúng không bị tiêu lượt bởi request của người khác.
        String emailKey = req.email().trim().toLowerCase(Locale.ROOT);
        limiter.check(Rule.LOGIN_FAILURE_EMAIL, emailKey);
        try {
            return respond(HttpStatus.OK, auth.login(req.email(), req.password()));
        } catch (ApiException e) {
            if ("INVALID_CREDENTIALS".equals(e.code())) {
                limiter.record(Rule.LOGIN_FAILURE_EMAIL, emailKey);
            }
            throw e;
        }
    }

    @PostMapping("/auth/google")
    public ResponseEntity<AuthResponse> loginWithGoogle(@Valid @RequestBody GoogleLoginRequest req,
                                                        HttpServletRequest http) {
        limiter.consume(Rule.LOGIN, http.getRemoteAddr());
        GoogleIdTokenVerifier.GoogleIdentity identity = googleTokens.verify(req.credential());
        return respond(HttpStatus.OK, auth.loginWithGoogle(identity.email(), identity.name()));
    }

    @PostMapping("/auth/refresh")
    public ResponseEntity<AuthResponse> refresh(@CookieValue(name = COOKIE, required = false) String rt,
                                                HttpServletRequest http) {
        requireAllowedOrigin(http);
        return respond(HttpStatus.OK, auth.refresh(rt));
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String rt,
                                       HttpServletRequest http) {
        requireAllowedOrigin(http);
        auth.logout(rt);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString()).build();
    }

    @GetMapping("/me")
    public UserDto me(Authentication authentication) {
        long userId;
        try {
            userId = Long.parseLong(authentication.getName());
        } catch (NumberFormatException e) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Token không hợp lệ");
        }
        return auth.me(userId);
    }

    private ResponseEntity<AuthResponse> respond(HttpStatus status, Session s) {
        return ResponseEntity.status(status)
            .header(HttpHeaders.SET_COOKIE, cookie(s.refreshToken(), tokens.refreshTtl()).toString())
            .body(new AuthResponse(s.accessToken(), s.user()));
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value)
            .httpOnly(true).secure(cookieSecure).sameSite("Strict").path(COOKIE_PATH).maxAge(maxAge).build();
    }

    /** Chống CSRF cho endpoint dùng cookie: Origin bắt buộc và phải thuộc CORS_ORIGINS. */
    private void requireAllowedOrigin(HttpServletRequest http) {
        String origin = http.getHeader(HttpHeaders.ORIGIN);
        if (origin == null || !allowedOrigins.contains(normalizeOrigin(origin))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Origin không được phép");
        }
    }

    /** Bỏ khoảng trắng và dấu '/' cuối để `https://x.com/` trong env vẫn khớp `https://x.com`. */
    static String normalizeOrigin(String origin) {
        String o = origin.trim();
        while (o.endsWith("/")) {
            o = o.substring(0, o.length() - 1);
        }
        return o;
    }
}
