package vn.smarttravel;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import vn.smarttravel.common.config.ClockConfig;

import java.time.Clock;
import java.time.ZonedDateTime;

/**
 * Clock cố định cho mọi IT: thứ Hai 2026-11-16 06:00 giờ Việt Nam. Các IT MockMvc import cùng bộ cấu hình
 * ({@link TestcontainersConfiguration} + lớp này) để dùng chung một Spring context và một container Postgres.
 * Ngoại lệ: {@code ErrorHandlingHttpIT} (RANDOM_PORT + filter thử) có context và container riêng.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FixedClockTestConfiguration {

    public static final ZonedDateTime NOW = ZonedDateTime.of(2026, 11, 16, 6, 0, 0, 0, ClockConfig.ZONE);

    @Bean
    @Primary
    Clock fixedClock() {
        return Clock.fixed(NOW.toInstant(), ClockConfig.ZONE);
    }
}
