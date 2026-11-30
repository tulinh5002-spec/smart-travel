package vn.smarttravel.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import vn.smarttravel.auth.repo.UserRepository;

import java.util.Locale;

/** Tạo tài khoản admin lúc khởi động từ ADMIN_EMAIL / ADMIN_PASSWORD nếu chưa tồn tại. */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final String email;
    private final String password;

    public AdminBootstrap(UserRepository users, PasswordEncoder encoder,
                          @Value("${app.admin.email:}") String email,
                          @Value("${app.admin.password:}") String password) {
        this.users = users;
        this.encoder = encoder;
        this.email = email.trim().toLowerCase(Locale.ROOT);
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isEmpty() || password.isEmpty()) {
            log.info("ADMIN_EMAIL/ADMIN_PASSWORD chưa đặt: bỏ qua việc tạo admin");
            return;
        }
        if (users.findByEmail(email).isEmpty()) {
            users.insert(email, encoder.encode(password), "Quản trị viên", "ADMIN");
            log.info("Đã tạo tài khoản admin {}", email);
        }
    }
}
