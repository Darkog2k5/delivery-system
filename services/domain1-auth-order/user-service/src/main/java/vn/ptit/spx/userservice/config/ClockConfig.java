package vn.ptit.spx.userservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Đồng hồ hệ thống dùng chung; unit test có thể thay bằng đồng hồ cố định để kiểm tra hết hạn OTP. */
@Configuration
public class ClockConfig {
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
