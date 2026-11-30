package vn.smarttravel.common.config;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import tools.jackson.databind.ObjectMapper;
import vn.smarttravel.common.error.GlobalExceptionHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
public class SecurityConfig {

    /** Endpoint đọc công khai (GET và HEAD). */
    private static final String[] PUBLIC_GET = {"/api/v1/areas", "/api/v1/tags", "/api/v1/places", "/api/v1/places/**",
        "/api/v1/stats/public", "/api/v1/weather/*", "/api/v1/public/itineraries/*", "/api/v1/ai/status"};

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, ObjectMapper mapper) throws Exception {
        AuthenticationEntryPoint unauthorized = (req, res, e) ->
            GlobalExceptionHandler.write(mapper, res, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Cần đăng nhập");
        AccessDeniedHandler forbidden = (req, res, e) ->
            GlobalExceptionHandler.write(mapper, res, HttpStatus.FORBIDDEN, "FORBIDDEN", "Bạn không có quyền thực hiện thao tác này");

        JwtAuthenticationConverter jwtConverter = new JwtAuthenticationConverter();
        jwtConverter.setJwtGrantedAuthoritiesConverter(jwt -> {
            String role = jwt.getClaimAsString("role");
            // Thiếu hoặc sai claim role thì không cấp quyền nào (tránh authority "ROLE_null").
            if ("USER".equals(role) || "ADMIN".equals(role)) {
                return List.<GrantedAuthority>of(new SimpleGrantedAuthority("ROLE_" + role));
            }
            return List.<GrantedAuthority>of();
        });

        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(Customizer.withDefaults())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
            .oauth2ResourceServer(o -> o
                .jwt(j -> j.jwtAuthenticationConverter(jwtConverter))
                .authenticationEntryPoint(unauthorized)
                .accessDeniedHandler(forbidden))
            .authorizeHttpRequests(a -> a
                // Lỗi ném ngoài MVC (filter…) được chuyển tới /error: giữ nguyên status gốc thay vì 401/403.
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers("/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.GET, PUBLIC_GET).permitAll()
                .requestMatchers(HttpMethod.HEAD, PUBLIC_GET).permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/google",
                    "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                // Lập lộ trình không cần đăng nhập (docs/API.md 🔓); lưu lộ trình mới cần
                .requestMatchers(HttpMethod.POST, "/api/v1/itineraries/generate", "/api/v1/itineraries/recompute")
                    .permitAll()
                // Chat: khách dùng được (docs/API.md 🔓); có Bearer thì tính lượt theo user.
                .requestMatchers(HttpMethod.POST, "/api/v1/chat/messages").permitAll()
                // D15: lượt hỏi + phiên của khách (chủ phiên = ai có id; phiên của user kiểm ở service → 404)
                .requestMatchers(HttpMethod.GET, "/api/v1/chat/quota", "/api/v1/chat/sessions/*/messages").permitAll()
                .requestMatchers(HttpMethod.PATCH, "/api/v1/chat/sessions/*").permitAll()
                .requestMatchers(HttpMethod.DELETE, "/api/v1/chat/sessions/*").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/chat/sessions").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/v1/chat/sessions").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/v1/me").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/places/*/reviews", "/api/v1/reviews/*/report")
                    .hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/v1/reviews/*").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/v1/reviews/*").hasAnyRole("USER", "ADMIN")
                // Lộ trình đã lưu (D11); quyền chủ sở hữu kiểm ở service (không phải chủ → 404)
                .requestMatchers(HttpMethod.POST, "/api/v1/itineraries").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/v1/itineraries", "/api/v1/itineraries/*")
                    .hasAnyRole("USER", "ADMIN")
                // D12: sửa / đổi tên / xoá / nhân bản / chia sẻ (chủ sở hữu), sao chép từ link chia sẻ
                .requestMatchers(HttpMethod.PUT, "/api/v1/itineraries/*").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.PATCH, "/api/v1/itineraries/*").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/v1/itineraries/*", "/api/v1/itineraries/*/share")
                    .hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/itineraries/*/duplicate", "/api/v1/itineraries/*/share",
                    "/api/v1/public/itineraries/*/copy").hasAnyRole("USER", "ADMIN")
                .anyRequest().denyAll());
        return http.build();
    }

    /** StrictHttpFirewall từ chối URL (vd `//`, `;jsessionid`): trả ProblemDetail 400 (`code` như mọi lỗi 400) thay vì trang lỗi mặc định. */
    @Bean
    RequestRejectedHandler requestRejectedHandler(ObjectMapper mapper) {
        return (req, res, e) ->
            GlobalExceptionHandler.write(mapper, res, HttpStatus.BAD_REQUEST,
                GlobalExceptionHandler.codeFor(HttpStatus.BAD_REQUEST), "Đường dẫn yêu cầu không hợp lệ");
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors-origins}") String origins) {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).toList());
        cfg.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cfg);
        return source;
    }
}
