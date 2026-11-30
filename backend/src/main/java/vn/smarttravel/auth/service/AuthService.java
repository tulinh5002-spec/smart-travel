package vn.smarttravel.auth.service;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.smarttravel.auth.dto.AuthDtos.UserDto;
import vn.smarttravel.auth.repo.UserRepository;
import vn.smarttravel.auth.repo.UserRepository.UserRow;
import vn.smarttravel.common.error.ApiException;

import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    /** Kết quả đăng nhập/đăng ký/refresh: access token + refresh token thô (đặt vào cookie). */
    public record Session(String accessToken, String refreshToken, UserDto user) {}

    private final UserRepository users;
    private final TokenService tokens;
    private final PasswordEncoder encoder;
    // Hash giả để thời gian phản hồi không lộ email có tồn tại hay không.
    private final String dummyHash;

    public AuthService(UserRepository users, TokenService tokens, PasswordEncoder encoder) {
        this.users = users;
        this.tokens = tokens;
        this.encoder = encoder;
        this.dummyHash = encoder.encode("dummy-password-for-timing");
    }

    @Transactional
    public Session register(String email, String password, String displayName) {
        try {
            UserRow u = users.insert(normalize(email), encoder.encode(password), displayName.trim(), "USER");
            return session(u);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Email đã được sử dụng");
        }
    }

    public Session login(String email, String password) {
        UserRow u = users.findByEmail(normalize(email)).orElse(null);
        boolean ok = encoder.matches(password, u != null ? u.passwordHash() : dummyHash);
        if (u == null || !ok) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng");
        }
        if (u.locked()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_LOCKED", "Tài khoản đã bị khóa");
        }
        return session(u);
    }

    @Transactional
    public Session loginWithGoogle(String email, String displayName) {
        String normalizedEmail = normalize(email);
        UserRow user = users.findByEmail(normalizedEmail).orElse(null);
        if (user == null) {
            user = users.insertIfAbsent(normalizedEmail, encoder.encode(UUID.randomUUID().toString()),
                    normalizeDisplayName(displayName, normalizedEmail), "USER")
                .orElseGet(() -> users.findByEmail(normalizedEmail).orElseThrow());
        }
        if (user.locked()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_LOCKED", "Tài khoản đã bị khóa");
        }
        return session(user);
    }

    // Thu hồi token cũ và cấp token mới nằm chung một transaction: lỗi giữa chừng thì không mất phiên.
    // noRollbackFor: việc thu hồi hàng loạt khi phát hiện dùng lại token vẫn phải được lưu dù ném 401.
    @Transactional(noRollbackFor = ApiException.class)
    public Session refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw unauthorized();
        }
        long userId = tokens.consumeRefreshToken(refreshToken).orElseThrow(AuthService::unauthorized);
        UserRow u = users.findById(userId).orElseThrow(AuthService::unauthorized);
        if (u.locked()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_LOCKED", "Tài khoản đã bị khóa");
        }
        return session(u);
    }

    public void logout(String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            // Chỉ thu hồi đúng token này; gọi lại logout (retry) không được đăng xuất các thiết bị khác.
            tokens.revokeRefreshToken(refreshToken);
        }
    }

    public UserDto me(long userId) {
        return users.findById(userId).map(AuthService::toDto).orElseThrow(AuthService::unauthorized);
    }

    private Session session(UserRow u) {
        return new Session(tokens.issueAccessToken(u), tokens.issueRefreshToken(u.id()), toDto(u));
    }

    private static UserDto toDto(UserRow u) {
        return new UserDto(u.id(), u.email(), u.displayName(), u.role());
    }

    private static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Phiên đăng nhập không hợp lệ hoặc đã hết hạn");
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeDisplayName(String displayName, String email) {
        String value = displayName == null || displayName.isBlank()
            ? email.substring(0, email.indexOf('@'))
            : displayName.trim();
        int length = value.codePointCount(0, value.length());
        return length <= 50 ? value : value.substring(0, value.offsetByCodePoints(0, 50));
    }
}
