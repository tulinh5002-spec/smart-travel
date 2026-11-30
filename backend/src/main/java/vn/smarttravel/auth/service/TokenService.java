package vn.smarttravel.auth.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import vn.smarttravel.auth.repo.RefreshTokenRepository;
import vn.smarttravel.auth.repo.UserRepository.UserRow;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class TokenService {

    private final JwtEncoder encoder;
    private final RefreshTokenRepository refreshTokens;
    private final Duration accessTtl;
    private final Duration refreshTtl;
    private final Duration reuseGrace;
    private final SecureRandom random = new SecureRandom();

    public TokenService(JwtEncoder encoder, RefreshTokenRepository refreshTokens,
                        @Value("${app.jwt.access-ttl:PT15M}") Duration accessTtl,
                        @Value("${app.jwt.refresh-ttl:P7D}") Duration refreshTtl,
                        @Value("${app.jwt.reuse-grace:PT30S}") Duration reuseGrace) {
        this.reuseGrace = reuseGrace;
        this.encoder = encoder;
        this.refreshTokens = refreshTokens;
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    public Duration refreshTtl() {
        return refreshTtl;
    }

    public String issueAccessToken(UserRow user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .subject(String.valueOf(user.id()))
            .claim("role", user.role())
            .issuedAt(now)
            .expiresAt(now.plus(accessTtl))
            .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue();
    }

    /** Sinh refresh token mới, lưu hash SHA-256, trả về giá trị thô để đặt vào cookie. */
    public String issueRefreshToken(long userId) {
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        refreshTokens.insert(userId, sha256(token), Instant.now().plus(refreshTtl));
        return token;
    }

    /** Thu hồi token (dùng một lần). Token đã thu hồi mà bị dùng lại thì thu hồi toàn bộ phiên của user. */
    public Optional<Long> consumeRefreshToken(String token) {
        String hash = sha256(token);
        Optional<Long> userId = refreshTokens.revokeActive(hash);
        if (userId.isEmpty()) {
            refreshTokens.revokeAllIfReused(hash, reuseGrace.toSeconds());
        }
        return userId;
    }

    /** Thu hồi một token (nếu còn hiệu lực), không kích hoạt phát hiện dùng lại. Dùng cho logout. */
    public void revokeRefreshToken(String token) {
        refreshTokens.revokeActive(sha256(token));
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
