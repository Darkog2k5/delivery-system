package vn.ptit.spx.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.ptit.spx.android.data.AuthData
import vn.ptit.spx.android.data.AuthOutcome
import vn.ptit.spx.android.data.AuthRules
import vn.ptit.spx.android.data.UserDto

class AuthRulesTest {
    private fun user(role: String) = UserDto(1, "SHIP_1", "Nguyễn Văn Tài", "0911000001", role, "HUB-Q1")
    private fun auth(token: String?, role: String = "ROLE_SHIPPER") = AuthData(token, "Bearer", 3600_000, user(role))

    @Test
    fun shipperWithTokenLogsIn() {
        val out = AuthRules.evaluate(true, auth("jwt"), "Success", "Lỗi")
        assertTrue(out is AuthOutcome.LoggedIn)
        assertEquals("jwt", (out as AuthOutcome.LoggedIn).token)
    }

    @Test
    fun registeredShipperWithoutTokenWaitsForApproval() {
        val out = AuthRules.evaluate(true, auth(null), "Đăng ký thành công. Hồ sơ tài xế đang chờ Quản trị viên duyệt", "Lỗi")
        assertEquals(AuthOutcome.PendingApproval("Đăng ký thành công. Hồ sơ tài xế đang chờ Quản trị viên duyệt"), out)
        // Không có message từ server vẫn báo chờ duyệt, không được coi là đăng nhập
        assertTrue(AuthRules.evaluate(true, auth(""), null, "Lỗi") is AuthOutcome.PendingApproval)
    }

    @Test
    fun shopAndAdminAreRejected() {
        val shop = AuthRules.evaluate(true, auth("jwt", "ROLE_CUSTOMER"), null, "Lỗi")
        assertTrue(shop is AuthOutcome.WrongRole)
        assertTrue((shop as AuthOutcome.WrongRole).message.contains("Shop"))
        assertTrue(AuthRules.evaluate(true, auth("jwt", "ROLE_ADMIN"), null, "Lỗi") is AuthOutcome.WrongRole)
    }

    @Test
    fun serverErrorKeepsServerMessage() {
        val out = AuthRules.evaluate(false, null, null, "Hồ sơ tài xế đang chờ Quản trị viên duyệt (ERR_SHIPPER_PENDING_APPROVAL)")
        assertEquals(AuthOutcome.Failed("Hồ sơ tài xế đang chờ Quản trị viên duyệt (ERR_SHIPPER_PENDING_APPROVAL)"), out)
    }

    @Test
    fun validatesPasswordOtpAndRegistration() {
        assertNull(AuthRules.validateNewPassword("abc123", "abc123"))
        assertEquals("Mật khẩu mới phải từ 6 đến 64 ký tự", AuthRules.validateNewPassword("abc", "abc"))
        assertEquals("Mật khẩu nhập lại không khớp", AuthRules.validateNewPassword("abc123", "abc124"))
        assertNull(AuthRules.validateOtp("012345"))
        assertEquals("Mã OTP gồm đúng 6 chữ số", AuthRules.validateOtp("12a456"))
        assertNull(AuthRules.validateRecoveryCode("1234-5678"))
        assertNull(AuthRules.validateRecoveryCode("1234 5678"))
        assertNotNull(AuthRules.validateRecoveryCode("1234-567"))
        assertNotNull(AuthRules.validateRecoveryCode("1234-567a"))
        assertEquals("1234-5678", AuthRules.formatRecoveryCode("12345678999"))
        assertEquals("123", AuthRules.formatRecoveryCode("1a2b3"))
        assertNull(AuthRules.validateRegister("Lê Văn A", "0912345678", "123456"))
        assertNull(AuthRules.validateRegister("Lê Văn A", "09123456789", "123456"))
        assertTrue(AuthRules.validateRegister("A", "0912345678", "123456")!!.contains("họ tên"))
        assertTrue(AuthRules.validateRegister("Lê Văn A", "912345678", "123456")!!.contains("Số điện thoại"))
        assertTrue(AuthRules.validateRegister("Lê Văn A", "0912345678", "123")!!.contains("Mật khẩu"))
    }
}
