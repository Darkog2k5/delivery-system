package vn.ptit.spx.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.ptit.spx.android.data.ApiErrorParser
import vn.ptit.spx.android.ui.WaybillUiHelper

class WaybillUiHelperTest {
    @Test
    fun normalizesGatewayUrlsCorrectly() {
        assertEquals("http://10.0.2.2:8080/", WaybillUiHelper.normalizeBaseUrl("http://10.0.2.2:8080"))
        assertEquals("http://192.168.1.10:8080/", WaybillUiHelper.normalizeBaseUrl("192.168.1.10:8080/"))
        assertEquals("http://10.0.2.2:8080/", WaybillUiHelper.normalizeBaseUrl("  "))
    }

    @Test
    fun mapsWaybillStatusAndEtaDatesToVietnamese() {
        assertEquals("Chờ lấy hàng", WaybillUiHelper.statusLabel("WAITING_FOR_PICKUP"))
        assertEquals("Giao thành công", WaybillUiHelper.statusLabel("DELIVERED"))
        assertEquals("Giao thất bại", WaybillUiHelper.statusLabel("FAILED"))
        assertEquals("Đã hủy", WaybillUiHelper.statusLabel("CANCELLED"))
        assertEquals("Liên miền Bắc - Nam", WaybillUiHelper.routeTypeLabel("CROSS_COUNTRY"))
        assertEquals("13/12/2026 - 15/12/2026", WaybillUiHelper.formatEtaRange("2026-12-13", "2026-12-15"))
    }

    @Test
    fun formatsDistanceAndDuration() {
        assertEquals("250 m", WaybillUiHelper.formatKm(0.25))
        assertEquals("22,83 km", WaybillUiHelper.formatKm(22.831))
        assertEquals("17 phút", WaybillUiHelper.formatDuration(17))
        assertEquals("2 giờ", WaybillUiHelper.formatDuration(120))
        assertEquals("1 giờ 15 phút", WaybillUiHelper.formatDuration(75))
        assertEquals("22,7%", WaybillUiHelper.formatPercent(22.66))
    }

    @Test
    fun notificationBadge() {
        assertNull(WaybillUiHelper.badgeText(0))
        assertEquals("7", WaybillUiHelper.badgeText(7))
        assertEquals("99+", WaybillUiHelper.badgeText(150))
    }

    @Test
    fun remittanceStatusLabels() {
        assertEquals("Chờ bưu cục xác nhận", WaybillUiHelper.remittanceStatusLabel("SUBMITTED"))
        assertEquals("Đã xác nhận", WaybillUiHelper.remittanceStatusLabel("CONFIRMED"))
        assertEquals("Bị từ chối", WaybillUiHelper.remittanceStatusLabel("REJECTED"))
    }

    @Test
    fun detectsPublicTrackingView() {
        assertTrue(WaybillUiHelper.isPublicView("PUBLIC"))
        assertTrue(WaybillUiHelper.isPublicView("PUBLIC_VERIFIED"))
        assertFalse(WaybillUiHelper.isPublicView("FULL"))
        assertFalse(WaybillUiHelper.isPublicView(null))
        assertTrue(WaybillUiHelper.isPhoneVerifiedView("PUBLIC_VERIFIED"))
        assertFalse(WaybillUiHelper.isPhoneVerifiedView("PUBLIC"))
        assertFalse(WaybillUiHelper.isPhoneVerifiedView(null))
    }

    @Test
    fun convertsUtcTimestampsToVietnamTime() {
        assertEquals("20:24 09/12/2026", WaybillUiHelper.formatDateTime("2026-12-09T13:24:46.973Z"))
        assertEquals("07:05 10/12/2026", WaybillUiHelper.formatDateTime("2026-12-10T00:05:00.123456Z"))
        assertEquals("abc", WaybillUiHelper.formatDateTime("abc"))
        assertEquals("09/12", WaybillUiHelper.shortDate("2026-12-09"))
    }

    @Test
    fun scalesPhotosBelowServerLimitKeepingAspectRatio() {
        assertEquals(1600 to 1200, WaybillUiHelper.scaledSize(4000, 3000))
        assertEquals(900 to 1600, WaybillUiHelper.scaledSize(2250, 4000))
        assertEquals(800 to 600, WaybillUiHelper.scaledSize(800, 600))
        assertEquals(0 to 0, WaybillUiHelper.scaledSize(0, 600))
    }

    @Test
    fun parsesStandardErrorEnvelope() {
        val body = """{"status":400,"message":"Ảnh không hợp lệ","data":{"errorCode":"ERR_PROOF_INVALID_TYPE"}}"""
        assertEquals("Ảnh không hợp lệ (ERR_PROOF_INVALID_TYPE)", ApiErrorParser.parse(body, 400, "Lỗi"))
        assertEquals("Chỉ có message", ApiErrorParser.parse("""{"status":409,"message":"Chỉ có message","data":null}""", 409, "Lỗi"))
        assertEquals("Lỗi (HTTP 404)", ApiErrorParser.parse("", 404, "Lỗi"))
        assertEquals("Lỗi (HTTP 502)", ApiErrorParser.parse("<html>Bad gateway</html>", 502, "Lỗi"))
    }
}
