package vn.ptit.spx.userservice.sms;

/** Nhà cung cấp SMS từ chối tin nhắn hoặc không kết nối được. */
public class SmsSendException extends RuntimeException {

    public SmsSendException(String message) {
        super(message);
    }

    public SmsSendException(String message, Throwable cause) {
        super(message, cause);
    }
}
