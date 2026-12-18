package vn.ptit.spx.userservice.sms;

/**
 * Cổng gửi SMS. Nhà cung cấp được chọn bằng cấu hình {@code sms.provider}
 * (log | speedsms | esms | twilio), xem {@link SmsConfig}.
 */
public interface SmsSender {

    /** Tên hiển thị của kênh gửi, ví dụ "SMS (SpeedSMS)". */
    String channelLabel();

    /** true nếu không gửi tin thật (chế độ giả lập, chỉ ghi log). */
    boolean simulated();

    /**
     * Gửi một tin nhắn tới số điện thoại Việt Nam (dạng 0xxxxxxxxx hoặc +84xxxxxxxxx).
     *
     * @throws SmsSendException khi nhà cung cấp từ chối hoặc không kết nối được
     */
    void send(String phone, String content);
}
