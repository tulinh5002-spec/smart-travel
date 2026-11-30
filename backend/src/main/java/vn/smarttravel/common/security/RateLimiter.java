package vn.smarttravel.common.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.smarttravel.common.error.ApiException;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;

/** Rate limit in-memory (Bucket4j + Caffeine), đủ cho 1 instance. Xem docs/PARAMS.md. */
@Component
public class RateLimiter {

    public enum Rule {
        LOGIN(5, Duration.ofMinutes(1)),
        /** Đếm số lần đăng nhập SAI theo email (không tính lần thành công). */
        LOGIN_FAILURE_EMAIL(10, Duration.ofMinutes(1)),
        REGISTER(3, Duration.ofDays(1)),
        /** Số review mới mỗi user mỗi ngày (sửa/xoá không tính). */
        REVIEW(10, Duration.ofDays(1)),
        /** Lần tạo lộ trình (generate, sau này cả copilot) mỗi IP mỗi giờ. */
        GENERATE(30, Duration.ofHours(1)),
        /** Tin chat (kể cả "tạo lại") của khách, theo IP. */
        CHAT_GUEST(20, Duration.ofHours(1)),
        /** Tin chat của user đã đăng nhập, theo user id. */
        CHAT_USER(60, Duration.ofHours(1));

        final int capacity;
        final Duration period;

        Rule(int capacity, Duration period) {
            this.capacity = capacity;
            this.period = period;
        }
    }

    // Mỗi rule một cache riêng để key của rule này không đẩy bucket của rule khác ra khỏi bộ nhớ.
    private final Map<Rule, Cache<String, Bucket>> caches = new EnumMap<>(Rule.class);

    public RateLimiter() {
        for (Rule rule : Rule.values()) {
            caches.put(rule, Caffeine.newBuilder()
                .expireAfterAccess(rule.period.plus(Duration.ofMinutes(1)))
                .maximumSize(100_000)
                .build());
        }
    }

    /** Tiêu một lượt; ném RATE_LIMITED (429) nếu hết. */
    public void consume(Rule rule, String key) {
        if (!bucket(rule, key).tryConsume(1)) {
            throw rateLimited();
        }
    }

    /** Chỉ kiểm tra còn lượt hay không, không tiêu; ném RATE_LIMITED (429) nếu hết. */
    public void check(Rule rule, String key) {
        if (bucket(rule, key).getAvailableTokens() < 1) {
            throw rateLimited();
        }
    }

    /** Tiêu một lượt nếu còn, không ném lỗi khi hết (dùng để ghi nhận lần thất bại). */
    public void record(Rule rule, String key) {
        bucket(rule, key).tryConsume(1);
    }

    /** Lượt đã dùng trong kỳ hiện tại; {@code resetIn}: còn bao lâu thì nạp lại đủ (0 nếu chưa dùng lượt nào). */
    public record Usage(int used, int limit, Duration resetIn) {}

    /** Xem lượt đã dùng mà không tiêu và không tạo bucket mới (khoá chưa từng dùng = 0 lượt). */
    public Usage usage(Rule rule, String key) {
        Bucket b = caches.get(rule).getIfPresent(key);
        if (b == null) return new Usage(0, rule.capacity, Duration.ZERO);
        long available = Math.max(0, b.getAvailableTokens());
        int used = (int) Math.min(rule.capacity, rule.capacity - available);
        // refillIntervally nạp đủ cả `capacity` một lần ở cuối kỳ: thời gian chờ để có đủ capacity = lúc đặt lại
        long nanos = used == 0 ? 0 : b.estimateAbilityToConsume(rule.capacity).getNanosToWaitForRefill();
        return new Usage(used, rule.capacity, Duration.ofNanos(Math.max(0, nanos)));
    }

    private Bucket bucket(Rule rule, String key) {
        return caches.get(rule).get(key, k -> Bucket.builder()
            .addLimit(Bandwidth.builder().capacity(rule.capacity).refillIntervally(rule.capacity, rule.period).build())
            .build());
    }

    private static ApiException rateLimited() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Thao tác quá nhiều lần, vui lòng thử lại sau");
    }
}
