package vn.smarttravel.auth.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import vn.smarttravel.common.error.ApiException;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleIdTokenVerifierTest {

    private static final String CLIENT_ID = "web-client-id";

    @Test
    void acceptsValidGoogleIdentityAndConfiguredAudience() {
        JwtDecoder decoder = token -> token("https://accounts.google.com", List.of(CLIENT_ID), true);
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier(CLIENT_ID, decoder);

        GoogleIdTokenVerifier.GoogleIdentity identity = verifier.verify("id-token");

        assertThat(identity.email()).isEqualTo("traveller@example.com");
        assertThat(identity.name()).isEqualTo("Google Traveller");
    }

    @Test
    void rejectsUnverifiedEmailOrWrongAudience() {
        AtomicReference<Jwt> decoded = new AtomicReference<>(token("https://accounts.google.com", List.of("other"), true));
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier(CLIENT_ID, ignored -> decoded.get());

        assertInvalid(verifier);
        decoded.set(token("https://accounts.google.com", List.of(CLIENT_ID), false));
        assertInvalid(verifier);
    }

    @Test
    void rejectsWhenClientIdIsNotConfigured() {
        GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier("", ignored -> token(
            "https://accounts.google.com", List.of(CLIENT_ID), true));

        assertThatThrownBy(() -> verifier.verify("id-token"))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    private static void assertInvalid(GoogleIdTokenVerifier verifier) {
        assertThatThrownBy(() -> verifier.verify("id-token"))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).status()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    private static Jwt token(String issuer, List<String> audiences, boolean emailVerified) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("signed-id-token")
            .header("alg", "RS256")
            .issuer(issuer)
            .audience(audiences)
            .subject("google-subject")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(60))
            .claim("email", "traveller@example.com")
            .claim("email_verified", emailVerified)
            .claim("name", "Google Traveller")
            .build();
    }
}
