package vn.ptit.spx.userservice.sms;

/** Chuẩn hóa số điện thoại Việt Nam cho các nhà cung cấp SMS. */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    /** "0909 123 456" | "+84909123456" | "84909123456" -> "0909123456" */
    public static String toLocal(String phone) {
        String digits = phone == null ? "" : phone.replaceAll("[^0-9]", "");
        if (digits.startsWith("84") && digits.length() >= 11) {
            return "0" + digits.substring(2);
        }
        return digits;
    }

    /** -> "84909123456" (định dạng các nhà cung cấp trong nước thường dùng) */
    public static String to84(String phone) {
        return "84" + toLocal(phone).substring(1);
    }

    /** -> "+84909123456" (E.164, dùng cho nhà cung cấp quốc tế) */
    public static String toE164(String phone) {
        return "+" + to84(phone);
    }

    /** "0909123456" -> "090****456" (không ghi số đầy đủ vào log) */
    public static String mask(String phone) {
        if (phone == null || phone.length() < 4) return "***";
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 3);
    }
}
