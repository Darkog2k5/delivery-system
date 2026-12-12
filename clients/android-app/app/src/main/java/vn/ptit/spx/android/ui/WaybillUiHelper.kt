package vn.ptit.spx.android.ui

import java.text.NumberFormat
import java.util.Locale

object WaybillUiHelper {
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
        val formatter = NumberFormat.getInstance(Locale("vi", "VN"))
        return "${formatter.format(amount)} đ"
    }
}
