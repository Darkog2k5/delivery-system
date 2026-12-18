package vn.ptit.spx.userservice.sms;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Locale;

/**
 * Chọn nhà cung cấp SMS theo {@code sms.provider}:
 * <ul>
 *   <li>{@code log} (mặc định) – giả lập, không gửi tin thật</li>
 *   <li>{@code speedsms} – cần {@code sms.speedsms.access-token}</li>
 *   <li>{@code esms} – cần {@code sms.esms.api-key}, {@code sms.esms.secret-key}</li>
 *   <li>{@code twilio} – cần {@code sms.twilio.account-sid}, {@code sms.twilio.auth-token}, {@code sms.twilio.from}</li>
 * </ul>
 * Thiếu khóa bắt buộc thì dịch vụ dừng ngay khi khởi động với thông báo rõ ràng,
 * tránh trường hợp tưởng đã gửi thật mà thực ra không.
 */
@Configuration
public class SmsConfig {

    private static final Logger log = LoggerFactory.getLogger(SmsConfig.class);

    @Bean
    public SmsSender smsSender(Environment env, RestTemplateBuilder builder) {
        String provider = env.getProperty("sms.provider", "log").trim().toLowerCase(Locale.ROOT);
        SmsSender sender = switch (provider) {
            case "", "log" -> new LogSmsSender();
            case "speedsms" -> new SpeedSmsSender(rest(builder, env),
                    env.getProperty("sms.speedsms.base-url", "https://api.speedsms.vn"),
                    require(env, "sms.speedsms.access-token", "SMS_SPEEDSMS_ACCESS_TOKEN"),
                    env.getProperty("sms.speedsms.sms-type", Integer.class, 2),
                    env.getProperty("sms.speedsms.sender", ""));
            case "esms" -> new EsmsSender(rest(builder, env),
                    env.getProperty("sms.esms.base-url", "https://rest.esms.vn"),
                    require(env, "sms.esms.api-key", "SMS_ESMS_API_KEY"),
                    require(env, "sms.esms.secret-key", "SMS_ESMS_SECRET_KEY"),
                    env.getProperty("sms.esms.sms-type", "2"),
                    env.getProperty("sms.esms.brandname", ""));
            case "twilio" -> new TwilioSmsSender(rest(builder, env),
                    env.getProperty("sms.twilio.base-url", "https://api.twilio.com"),
                    require(env, "sms.twilio.account-sid", "SMS_TWILIO_ACCOUNT_SID"),
                    require(env, "sms.twilio.auth-token", "SMS_TWILIO_AUTH_TOKEN"),
                    require(env, "sms.twilio.from", "SMS_TWILIO_FROM"));
            default -> throw new IllegalStateException(
                    "sms.provider='" + provider + "' không hợp lệ. Chọn một trong: log, speedsms, esms, twilio");
        };
        log.info("Kênh gửi OTP: {}", sender.channelLabel());
        return sender;
    }

    private static RestTemplate rest(RestTemplateBuilder builder, Environment env) {
        long connectMs = env.getProperty("sms.connect-timeout-ms", Long.class, 3000L);
        long readMs = env.getProperty("sms.read-timeout-ms", Long.class, 10000L);
        return builder.requestFactory(() -> {
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectMs)).build();
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
            factory.setReadTimeout(Duration.ofMillis(readMs));
            return factory;
        }).build();
    }

    private static String require(Environment env, String key, String envName) {
        String value = env.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Thiếu cấu hình " + key + " (biến môi trường " + envName
                    + ") cho nhà cung cấp SMS đã chọn");
        }
        return value.trim();
    }
}
