package vn.smarttravel.place.seed;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Chạy khi bật profile `seed` (vd. `-Dspring-boot.run.profiles=local,seed`). Lỗi dữ liệu làm app không khởi động. */
@Component
@Profile("seed")
public class SeedRunner implements ApplicationRunner {

    private final SeedService seed;

    public SeedRunner(SeedService seed) {
        this.seed = seed;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed.load();
    }
}
