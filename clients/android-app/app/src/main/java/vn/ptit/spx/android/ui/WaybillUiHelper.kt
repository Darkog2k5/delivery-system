package vn.ptit.spx.android.ui

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object WaybillUiHelper {
    private val VN = Locale("vi", "VN")
    private val VN_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")

    val STATUS_STEPS = listOf(
        "CREATED" to "1. Tạo đơn",
        "WAITING_FOR_PICKUP" to "2. Chờ lấy",
        "PICKED_UP" to "3. Đã lấy",
        "IN_TRANSIT" to "4. Trung chuyển",
        "OUT_FOR_DELIVERY" to "5. Đang giao",
        "DELIVERED" to "6. Hoàn tất"
    )

    fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "http://10.0.2.2:8080/"
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
        return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
    }

    fun statusLabel(status: String): String = when (status) {
        "CREATED" -> "Mới tạo"
        "WAITING_FOR_PICKUP" -> "Chờ lấy hàng"
        "PICKED_UP" -> "Đã lấy hàng"
        "IN_TRANSIT" -> "Đang luân chuyển"
        "OUT_FOR_DELIVERY" -> "Đang đi giao"
        "DELIVERED" -> "Giao thành công"
        "FAILED" -> "Giao thất bại"
        "CANCELLED" -> "Đã hủy"
        else -> status
    }

    fun statusStepIndex(status: String): Int = when (status) {
        "CREATED" -> 0
        "WAITING_FOR_PICKUP" -> 1
        "PICKED_UP" -> 2
        "IN_TRANSIT" -> 3
        "OUT_FOR_DELIVERY" -> 4
        "DELIVERED" -> 5
        "FAILED" -> 4
        else -> 0
    }

    fun routeTypeLabel(routeType: String?): String = when (routeType) {
        "INTRA_PROVINCE" -> "Nội tỉnh / Nội thành"
        "INTRA_REGION" -> "Nội miền"
        "ADJACENT_REGION" -> "Cận miền"
        "CROSS_COUNTRY" -> "Liên miền Bắc - Nam"
        else -> routeType ?: "Toàn quốc"
    }

    fun regionLabel(region: String?): String = when (region) {
        "NAM" -> "Miền Nam"
        "TRUNG" -> "Miền Trung & Tây Nguyên"
        "BAC" -> "Miền Bắc"
        else -> region ?: "Khác"
    }

    fun formatIsoDateVi(isoDate: String?): String {
        if (isoDate.isNullOrBlank()) return ""
        val clean = isoDate.take(10)
        val parts = clean.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else clean
    }

    fun formatEtaRange(fromDate: String?, toDate: String?): String? {
        if (fromDate.isNullOrBlank() && toDate.isNullOrBlank()) return null
        if (!fromDate.isNullOrBlank() && !toDate.isNullOrBlank()) {
            return "${formatIsoDateVi(fromDate)} - ${formatIsoDateVi(toDate)}"
        }
        return formatIsoDateVi(fromDate ?: toDate)
    }

    fun formatVnd(amount: Long): String {
        val formatter = NumberFormat.getInstance(VN)
        return "${formatter.format(amount)} đ"
    }

    /** 3.256 -> "3,26 km"; dưới 1 km hiển thị mét. */
    fun formatKm(km: Double): String =
        if (km < 1.0) "${Math.round(km * 1000)} m" else String.format(VN, "%.2f km", km)

    /** 75 -> "1 giờ 15 phút". */
    fun formatDuration(minutes: Int): String = when {
        minutes < 60 -> "$minutes phút"
        minutes % 60 == 0 -> "${minutes / 60} giờ"
        else -> "${minutes / 60} giờ ${minutes % 60} phút"
    }

    fun formatPercent(value: Double): String = String.format(VN, "%.1f%%", value)

    /** Số trên chuông thông báo. */
    fun badgeText(unread: Int): String? = when {
        unread <= 0 -> null
        unread > 99 -> "99+"
        else -> unread.toString()
    }

    fun remittanceStatusLabel(status: String): String = when (status) {
        "SUBMITTED" -> "Chờ bưu cục xác nhận"
        "CONFIRMED" -> "Đã xác nhận"
        "REJECTED" -> "Bị từ chối"
        else -> status
    }

    /** Bản tra cứu rút gọn (người không có quyền xem đầy đủ), kể cả khi đã xác minh SĐT người nhận. */
    fun isPublicView(detailLevel: String?): Boolean =
        detailLevel.equals("PUBLIC", ignoreCase = true) || isPhoneVerifiedView(detailLevel)

    /** Bản công khai sau khi nhập đúng 4 số cuối SĐT người nhận (thấy tên viết tắt người nhận / tài xế). */
    fun isPhoneVerifiedView(detailLevel: String?): Boolean = detailLevel.equals("PUBLIC_VERIFIED", ignoreCase = true)

    /**
     * ISO-8601 UTC ("2026-12-09T13:24:46.973Z", có/không phần lẻ giây) -> "20:24 09/12/2026" giờ Việt Nam.
     * Không dùng java.time để chạy được từ Android 7 (minSdk 24) mà không cần desugaring.
     */
    fun formatDateTime(iso: String?): String {
        if (iso.isNullOrBlank() || iso.length < 19) return iso ?: ""
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val date = parser.parse(iso.substring(0, 19)) ?: return iso
            SimpleDateFormat("HH:mm dd/MM/yyyy", VN).apply { timeZone = VN_ZONE }.format(date)
        } catch (_: Exception) {
            iso
        }
    }

    /** "2026-12-09" -> "09/12". */
    fun shortDate(isoDate: String): String {
        val parts = isoDate.take(10).split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}" else isoDate
    }

    /**
     * Kích thước ảnh sau khi thu nhỏ để cạnh dài nhất ≤ maxEdge (giữ tỉ lệ, không phóng to).
     * Ảnh camera 12MP nặng vài MB – thu về ~1600px để luôn dưới giới hạn 5MB của server.
     */
    fun scaledSize(width: Int, height: Int, maxEdge: Int = 1600): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val longest = maxOf(width, height)
        if (longest <= maxEdge) return width to height
        val ratio = maxEdge.toDouble() / longest
        return maxOf(1, Math.round(width * ratio).toInt()) to maxOf(1, Math.round(height * ratio).toInt())
    }
}
