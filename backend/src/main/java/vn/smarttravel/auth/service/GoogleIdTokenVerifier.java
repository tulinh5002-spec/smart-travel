package vn.smarttravel.auth.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import vn.smarttravel.common.error.ApiException;

import java.util.Set;

@Component
public class GoogleIdTokenVerifier {

    public record GoogleIdentity(String email, String name) {}

    private static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private final JwtDecoder decoder;
    private final String clientId;

    @Autowired
    public GoogleIdTokenVerifier(@Value("${app.auth.google.client-id:}") String clientId) {
        this(clientId, googleDecoder());
    }

    GoogleIdTokenVerifier(String clientId, JwtDecoder decoder) {
        this.clientId = clientId.trim();
        this.decoder = decoder;
    }

    private static JwtDecoder googleDecoder() {
        NimbusJwtDecoder googleDecoder = NimbusJwtDecoder
            .withJwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
            .build();
        googleDecoder.setJwtValidator(JwtValidators.createDefault());
        return googleDecoder;
    }

    public GoogleIdentity verify(String credential) {
        if (clientId.isEmpty()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_LOGIN_NOT_CONFIGURED",
                "Đăng nhập Google chưa được cấu hình");
        }

        Jwt jwt;
        try {
            jwt = decoder.decode(credential);
        } catch (JwtException e) {
            throw invalidCredential();
        }

        String issuer = jwt.getIssuer() == null ? "" : jwt.getIssuer().toString();
        String email = jwt.getClaimAsString("email");
        String subject = jwt.getSubject();
        boolean audienceValid = jwt.getAudience().contains(clientId)
            && (jwt.getAudience().size() == 1 || clientId.equals(jwt.getClaimAsString("azp")));
        if (!ISSUERS.contains(issuer)
            || !audienceValid
            || !Boolean.TRUE.equals(jwt.getClaim("email_verified"))
            || email == null || email.isBlank() || email.length() > 254
            || !email.contains("@") || email.startsWith("@") || email.endsWith("@")
            || subject == null || subject.isBlank()) {
            throw invalidCredential();
        }
        return new GoogleIdentity(email, jwt.getClaimAsString("name"));
    }

    private static ApiException invalidCredential() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_GOOGLE_CREDENTIAL",
            "Không xác minh được tài khoản Google");
    }
}
