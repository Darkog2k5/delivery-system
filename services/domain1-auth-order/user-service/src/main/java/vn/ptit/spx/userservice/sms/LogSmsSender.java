package vn.ptit.spx.userservice.sms;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Chế độ mặc định khi chưa cấu hình nhà cung cấp: không gửi tin thật, chỉ ghi log (không ghi nội dung chứa OTP). */
public class LogSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(LogSmsSender.class);

    @Override
    public String channelLabel() {
        return "SMS (mô phỏng)";
    }

    @Override
    public boolean simulated() {
        return true;
    }

    @Override
    public void send(String phone, String content) {
        log.info("[SMS-SIMULATED] Gửi {} ký tự tới {}", content.length(), PhoneNumbers.mask(phone));
    }
}
