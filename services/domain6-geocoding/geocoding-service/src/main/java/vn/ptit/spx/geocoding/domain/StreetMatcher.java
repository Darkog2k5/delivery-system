package vn.ptit.spx.geocoding.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kiểm tra kết quả bản đồ có đúng tên đường trong địa chỉ hay không. Nominatim tìm "mờ", nên
 * "58 Trường Sơn" có thể khớp nhầm sang "Trường Chinh"; khi đó thà dùng tọa độ gần đúng còn hơn
 * báo EXACT sai chỗ.
 */
public final class StreetMatcher {

    private static final Pattern HOUSE_NUMBER = Pattern.compile("^(\\d+[a-z]?)( |$)");

    private StreetMatcher() {}

    /** Chữ thường, bỏ dấu, chỉ giữ chữ/số và một khoảng trắng giữa các từ. */
    public static String normalize(String s) {
        if (s == null) return "";
        String noMarks = Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace('đ', 'd').replace('Đ', 'D');
        return noMarks.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }

    /**
     * Tên đường lấy từ địa chỉ: bỏ số nhà ở đầu và chữ "đường". Trả về null khi không tách được
     * tên đường rõ ràng (vd. "Hẻm 12/3 ..."), lúc đó không kiểm tra tên đường.
     */
    public static String streetOf(String address) {
        if (address == null) return null;
        String firstPart = address.split(",", 2)[0];
        String n = normalize(firstPart)
                .replaceFirst("^(so )?(\\d+[a-z]?( |$))+", "")
                .replaceFirst("^(duong|d) ", "")
                .trim();
        if (n.length() < 3 || n.matches(".*\\d.*")) return null;
        return n;
    }

    /** Số nhà ở đầu địa chỉ ("97", "88a"), bỏ số 0 đứng đầu; null nếu không có. */
    public static String houseNumberOf(String address) {
        if (address == null) return null;
        String n = normalize(address.split(",", 2)[0]).replaceFirst("^so ", "");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+[a-z]?)( |$)").matcher(n);
        return m.find() ? stripZeros(m.group(1)) : null;
    }

    /** Kết quả bản đồ có ghi đúng số nhà (khớp cả từ, không tính số 0 đứng đầu). */
    public static boolean mentionsHouseNumber(String displayName, String houseNumber) {
        if (houseNumber == null) return false;
        for (String token : normalize(displayName).split(" ")) {
            if (stripZeros(token).equals(houseNumber)) return true;
        }
        return false;
    }

    private static String stripZeros(String s) {
        return s.replaceFirst("^0+(?=\\d)", "");
    }

    /** Kết quả bản đồ có chứa tên đường (so khớp không dấu). */
    public static boolean mentions(String displayName, String street) {
        if (street == null) return true;
        return (" " + normalize(displayName) + " ").contains(" " + street + " ");
    }
}
