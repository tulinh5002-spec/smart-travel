package vn.smarttravel.auth.web;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import vn.smarttravel.FixedClockTestConfiguration;
import vn.smarttravel.TestcontainersConfiguration;
import vn.smarttravel.auth.service.GoogleIdTokenVerifier;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import({TestcontainersConfiguration.class, FixedClockTestConfiguration.class})
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerIT {

    private static final String ORIGIN = "http://localhost:5173";
    private static final String PASSWORD = "Matkhau-123";
    private static final AtomicInteger IP = new AtomicInteger(1);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired JwtEncoder jwtEncoder;
    @MockitoBean GoogleIdTokenVerifier googleTokens;

    /** Mỗi test dùng một IP riêng để rate limit không ảnh hưởng lẫn nhau. */
    private static MockHttpServletRequestBuilder from(MockHttpServletRequestBuilder b, String ip) {
        return b.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    private static String newIp() {
        return "10.0.0." + IP.getAndIncrement();
    }

    private static String newEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    private MvcResult register(String email, String ip) throws Exception {
        return mvc.perform(from(post("/api/v1/auth/register"), ip).contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"email":"%s","password":"%s","displayName":"Người dùng"}""".formatted(email, PASSWORD))).andReturn();
    }

    private MvcResult login(String email, String password, String ip) throws Exception {
        return mvc.perform(from(post("/api/v1/auth/login"), ip).contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"email":"%s","password":"%s"}""".formatted(email, password))).andReturn();
    }

    private MvcResult refresh(String rt) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").header("Origin", ORIGIN).cookie(new Cookie("rt", rt)))
            .andReturn();
    }

    private String accessToken(MvcResult r) throws Exception {
        JsonNode n = mapper.readTree(r.getResponse().getContentAsString());
        return n.get("accessToken").asString();
    }

    private static String refreshCookie(MvcResult r) {
        Cookie c = r.getResponse().getCookie("rt");
        assertThat(c).as("cookie rt").isNotNull();
        return c.getValue();
    }

    @Test
    void fullFlowRegisterLoginMeRefreshLogout() throws Exception {
        String email = newEmail();
        String ip = newIp();

        MvcResult reg = register(email, ip);
        assertThat(reg.getResponse().getStatus()).isEqualTo(201);
        Cookie rtCookie = reg.getResponse().getCookie("rt");
        assertThat(rtCookie.isHttpOnly()).isTrue();
        assertThat(rtCookie.getPath()).isEqualTo("/api/v1/auth");
        assertThat(reg.getResponse().getHeader("Set-Cookie")).contains("SameSite=Strict");

        MvcResult log = login(email.toUpperCase(), PASSWORD, ip);
        assertThat(log.getResponse().getStatus()).isEqualTo(200);

        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + accessToken(log)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(email))
            .andExpect(jsonPath("$.role").value("USER"))
            .andExpect(jsonPath("$.displayName").value("Người dùng"));

        MvcResult ref = refresh(refreshCookie(log));
        assertThat(ref.getResponse().getStatus()).isEqualTo(200);
        assertThat(accessToken(ref)).isNotBlank();
        String rotated = refreshCookie(ref);
        assertThat(rotated).isNotEqualTo(refreshCookie(log));

        mvc.perform(post("/api/v1/auth/logout").header("Origin", ORIGIN).cookie(new Cookie("rt", rotated)))
            .andExpect(status().isNoContent());
        assertThat(refresh(rotated).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void refreshTokenIsRotatedAndReuseRevokesSession() throws Exception {
        String email = newEmail();
        MvcResult log = login(email, PASSWORD, newIp()); // chưa có user
        assertThat(log.getResponse().getStatus()).isEqualTo(401);

        String ip = newIp();
        register(email, ip);
        String first = refreshCookie(login(email, PASSWORD, ip));

        MvcResult second = refresh(first);
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        String newToken = refreshCookie(second);

        // Trong khoảng grace (hai tab refresh cùng lúc): token cũ bị 401 nhưng token mới vẫn dùng được.
        assertThat(refresh(first).getResponse().getStatus()).isEqualTo(401);
        MvcResult third = refresh(newToken);
        assertThat(third.getResponse().getStatus()).isEqualTo(200);
        String latest = refreshCookie(third);

        // Quá grace: dùng lại token cũ bị coi là bị đánh cắp, thu hồi luôn token mới nhất.
        jdbc.sql("""
                UPDATE refresh_token SET revoked_at = now() - interval '5 minutes'
                WHERE revoked_at IS NOT NULL AND user_id = (SELECT id FROM app_user WHERE email = :e)""")
            .param("e", email).update();
        assertThat(refresh(first).getResponse().getStatus()).isEqualTo(401);
        assertThat(refresh(latest).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void refreshRequiresAllowedOrigin() throws Exception {
        String email = newEmail();
        String ip = newIp();
        register(email, ip);
        String rt = refreshCookie(login(email, PASSWORD, ip));

        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("rt", rt)))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post("/api/v1/auth/refresh").header("Origin", "http://evil.example").cookie(new Cookie("rt", rt)))
            .andExpect(status().isForbidden());
        // Token vẫn dùng được sau khi bị chặn do Origin.
        assertThat(refresh(rt).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void refreshWithoutCookieIsUnauthorized() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh").header("Origin", ORIGIN))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() throws Exception {
        String email = newEmail();
        String ip = newIp();
        assertThat(register(email, ip).getResponse().getStatus()).isEqualTo(201);
        MvcResult dup = register(email.toUpperCase(), ip);
        assertThat(dup.getResponse().getStatus()).isEqualTo(409);
        assertThat(dup.getResponse().getContentAsString()).contains("EMAIL_TAKEN");
    }

    @Test
    void registerValidatesInput() throws Exception {
        mvc.perform(from(post("/api/v1/auth/register"), newIp()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"khong-phai-email","password":"123","displayName":" "}"""))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[?(@.field=='email')]").exists())
            .andExpect(jsonPath("$.errors[?(@.field=='password')]").exists())
            .andExpect(jsonPath("$.errors[?(@.field=='displayName')]").exists());
    }

    @Test
    void wrongPasswordIsInvalidCredentials() throws Exception {
        String email = newEmail();
        String ip = newIp();
        register(email, ip);
        mvc.perform(from(post("/api/v1/auth/login"), ip).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"%s","password":"sai-mat-khau"}""".formatted(email)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void lockedAccountCannotLogin() throws Exception {
        String email = newEmail();
        String ip = newIp();
        register(email, ip);
        jdbc.sql("UPDATE app_user SET locked = true WHERE email = :e").param("e", email).update();
        MvcResult r = login(email, PASSWORD, ip);
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
        assertThat(r.getResponse().getContentAsString()).contains("ACCOUNT_LOCKED");
    }

    @Test
    void meRequiresValidToken() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer khong.phai.jwt"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void adminIsSeededFromConfig() throws Exception {
        MvcResult r = login("admin@test.local", "Admin-Pass-123", newIp());
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + accessToken(r)))
            .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void googleSignInCreatesAccountAndReusesVerifiedEmail() throws Exception {
        String email = newEmail();
        String credential = "verified-google-token";
        when(googleTokens.verify(credential))
            .thenReturn(new GoogleIdTokenVerifier.GoogleIdentity(email, "Google Traveller"));

        MvcResult first = mvc.perform(from(post("/api/v1/auth/google"), newIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"credential":"%s"}""".formatted(credential)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.email").value(email))
            .andExpect(jsonPath("$.user.displayName").value("Google Traveller"))
            .andExpect(jsonPath("$.user.role").value("USER"))
            .andReturn();

        assertThat(refreshCookie(first)).isNotBlank();
        assertThat(jdbc.sql("SELECT count(*) FROM app_user WHERE email = :e").param("e", email)
            .query(Long.class).single()).isEqualTo(1);

        MvcResult second = mvc.perform(from(post("/api/v1/auth/google"), newIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"credential":"%s"}""".formatted(credential)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.email").value(email))
            .andReturn();
        assertThat(refreshCookie(second)).isNotBlank();
        assertThat(jdbc.sql("SELECT count(*) FROM app_user WHERE email = :e").param("e", email)
            .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void loginIsRateLimitedPerIp() throws Exception {
        String ip = newIp();
        for (int i = 0; i < 5; i++) {
            assertThat(login("ai-do@example.com", "x", ip).getResponse().getStatus()).isEqualTo(401);
        }
        MvcResult r = login("ai-do@example.com", "x", ip);
        assertThat(r.getResponse().getStatus()).isEqualTo(429);
        assertThat(r.getResponse().getContentAsString()).contains("RATE_LIMITED");
        // IP khác không bị ảnh hưởng.
        assertThat(login("ai-do@example.com", "x", newIp()).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void loginIsRateLimitedPerEmailAcrossIps() throws Exception {
        String email = newEmail();
        for (int i = 0; i < 10; i++) {
            assertThat(login(email, "x", newIp()).getResponse().getStatus()).isEqualTo(401);
        }
        MvcResult r = login(email, "x", newIp());
        assertThat(r.getResponse().getStatus()).isEqualTo(429);
        assertThat(r.getResponse().getContentAsString()).contains("RATE_LIMITED");
    }

    @Test
    void successfulLoginsDoNotConsumeEmailFailureQuota() throws Exception {
        String email = newEmail();
        register(email, newIp());
        // Nhiều lần đăng nhập đúng từ nhiều IP khác nhau không được làm cạn giới hạn theo email.
        for (int i = 0; i < 12; i++) {
            assertThat(login(email, PASSWORD, newIp()).getResponse().getStatus()).isEqualTo(200);
        }
    }

    @Test
    void victimCanStillLoginAfterFewFailuresBelowThreshold() throws Exception {
        String email = newEmail();
        register(email, newIp());
        for (int i = 0; i < 9; i++) {
            login(email, "sai-mat-khau", newIp());
        }
        assertThat(login(email, PASSWORD, newIp()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void passwordLimitIsMeasuredInUtf8BytesNotCharacters() throws Exception {
        String longVietnamese = "ệ".repeat(30); // 30 ký tự nhưng 90 byte
        mvc.perform(from(post("/api/v1/auth/register"), newIp()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"%s","password":"%s","displayName":"A"}""".formatted(newEmail(), longVietnamese)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[?(@.field=='password')]").exists());
        // 24 ký tự x 3 byte = 72 byte: đúng giới hạn nên được chấp nhận.
        mvc.perform(from(post("/api/v1/auth/register"), newIp()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"%s","password":"%s","displayName":"A"}""".formatted(newEmail(), "ệ".repeat(24))))
            .andExpect(status().isCreated());
    }

    @Test
    void loginRejectsPasswordOver72Utf8Bytes() throws Exception {
        String longVietnamese = "ệ".repeat(30); // 30 ký tự nhưng 90 byte
        mvc.perform(from(post("/api/v1/auth/login"), newIp()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"%s","password":"%s"}""".formatted(newEmail(), longVietnamese)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.errors[?(@.field=='password')]").exists());
    }

    @Test
    void lockedAccountDoesNotConsumeEmailFailureQuota() throws Exception {
        String email = newEmail();
        register(email, newIp());
        jdbc.sql("UPDATE app_user SET locked = true WHERE email = :e").param("e", email).update();

        for (int i = 0; i < 12; i++) {
            MvcResult r = login(email, PASSWORD, newIp());
            assertThat(r.getResponse().getStatus()).isEqualTo(403);
            assertThat(r.getResponse().getContentAsString()).contains("ACCOUNT_LOCKED");
        }

        jdbc.sql("UPDATE app_user SET locked = false WHERE email = :e").param("e", email).update();
        assertThat(login(email, PASSWORD, newIp()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void loginRejectsOversizedEmail() throws Exception {
        mvc.perform(from(post("/api/v1/auth/login"), newIp()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"%s@example.com","password":"x"}""".formatted("a".repeat(300))))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[?(@.field=='email')]").exists());
    }

    @Test
    void repeatedLogoutDoesNotRevokeOtherSessions() throws Exception {
        String email = newEmail();
        String ip = newIp();
        register(email, ip);
        String sessionA = refreshCookie(login(email, PASSWORD, ip));
        String sessionB = refreshCookie(login(email, PASSWORD, ip));

        for (int i = 0; i < 2; i++) { // lần 2 dùng lại token đã thu hồi
            mvc.perform(post("/api/v1/auth/logout").header("Origin", ORIGIN).cookie(new Cookie("rt", sessionA)))
                .andExpect(status().isNoContent());
        }
        assertThat(refresh(sessionB).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void originWithTrailingSlashIsNormalized() throws Exception {
        String email = newEmail();
        String ip = newIp();
        register(email, ip);
        String rt = refreshCookie(login(email, PASSWORD, ip));
        // Origin thật của trình duyệt không có '/', nhưng so khớp phải chịu được cả hai dạng.
        mvc.perform(post("/api/v1/auth/refresh").header("Origin", ORIGIN + "/").cookie(new Cookie("rt", rt)))
            .andExpect(status().isOk());
    }

    @Test
    void tokenWithNonNumericSubjectIsUnauthorizedNotServerError() throws Exception {
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + signedToken("khong-phai-so", "USER")))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void tokenWithoutValidRoleHasNoAuthority() throws Exception {
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + signedToken("1", null)))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + signedToken("1", "SUPERUSER")))
            .andExpect(status().isForbidden());
    }

    private String signedToken(String subject, String role) {
        var claims = JwtClaimsSet.builder().subject(subject)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300));
        if (role != null) {
            claims.claim("role", role);
        }
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
            .getTokenValue();
    }

    @Test
    void registerIsRateLimitedPerIp() throws Exception {
        String ip = newIp();
        for (int i = 0; i < 3; i++) {
            assertThat(register(newEmail(), ip).getResponse().getStatus()).isEqualTo(201);
        }
        assertThat(register(newEmail(), ip).getResponse().getStatus()).isEqualTo(429);
    }
}
