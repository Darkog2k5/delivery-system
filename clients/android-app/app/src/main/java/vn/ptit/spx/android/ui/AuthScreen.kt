package vn.ptit.spx.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.*

private val FDeliOrange = Color(0xFFEE4D2D)
private val SuccessGreen = Color(0xFF047857)
private val ErrorRed = Color(0xFFBE123C)

private enum class FDeliAuthMode { LOGIN, REGISTER, FORGOT }

@Composable
fun AuthScreen(
    api: SpxApiService,
    sessionManager: SessionManager,
    currentRole: String?,
    onOpenProfile: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onAuthChanged: (String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(FDeliAuthMode.LOGIN) }
    var identifier by remember { mutableStateOf("SHOP_01") }
    var password by remember { mutableStateOf("123456") }
    var fullName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var registerRole by remember { mutableStateOf("CUSTOMER") }
    var defaultAddress by remember { mutableStateOf("120 Lê Lợi, Quận 1, TP. Hồ Chí Minh") }

    // UC03: quên mật khẩu
    var otpSent by remember { mutableStateOf<ForgotPasswordResult?>(null) }
    var otp by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    var errorMsg by remember { mutableStateOf<String?>(null) }
    var infoMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    fun switchMode(next: FDeliAuthMode) {
        mode = next
        errorMsg = null
        infoMsg = null
        otpSent = null
        otp = ""
        newPassword = ""
        confirmPassword = ""
        if (next == FDeliAuthMode.REGISTER) password = ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF8FAFC))
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        if (!currentRole.isNullOrBlank() && !sessionManager.getToken().isNullOrBlank()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "Tài khoản đang đăng nhập",
                        fontSize = 12.sp,
                        color = Color(0xFF64748B)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        sessionManager.getFullName() ?: "Người dùng FDeli",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        "Mã: ${sessionManager.getUserCode()} · Vai trò: ${currentRole.removePrefix("ROLE_")}",
                        fontSize = 13.sp,
                        color = FDeliOrange,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Gateway: ${sessionManager.getGatewayUrl()}",
                        fontSize = 11.sp,
                        color = Color(0xFF64748B)
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onOpenProfile, modifier = Modifier.weight(1f)) {
                            Text("Hồ sơ cá nhân", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onOpenNotifications, modifier = Modifier.weight(1f)) {
                            Text("Thông báo", fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            sessionManager.clearSession()
                            onAuthChanged(null)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Đăng xuất để đổi vai trò khác")
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    "Cổng Đăng Nhập Tập Trung FDeli (JWT RBAC)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Text(
                    "Đăng nhập, đăng ký hoặc khôi phục mật khẩu cho mọi vai trò: Chủ Shop, Quản trị Admin, Tài xế Shipper",
                    fontSize = 11.sp,
                    color = Color(0xFF64748B)
                )
                Spacer(Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == FDeliAuthMode.LOGIN,
                        onClick = { switchMode(FDeliAuthMode.LOGIN) },
                        label = { Text("Đăng nhập") }
                    )
                    FilterChip(
                        selected = mode == FDeliAuthMode.REGISTER,
                        onClick = { switchMode(FDeliAuthMode.REGISTER) },
                        label = { Text("Đăng ký") }
                    )
                    FilterChip(
                        selected = mode == FDeliAuthMode.FORGOT,
                        onClick = { switchMode(FDeliAuthMode.FORGOT) },
                        label = { Text("Quên MK") }
                    )
                }

                Spacer(Modifier.height(10.dp))

                errorMsg?.let {
                    Text(it, color = ErrorRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                }
                infoMsg?.let {
                    Text(it, color = SuccessGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                }

                when (mode) {
                    FDeliAuthMode.REGISTER -> {
                        OutlinedTextField(
                            value = fullName,
                            onValueChange = { fullName = it },
                            label = { Text("Họ và tên / Tên Shop") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Số điện thoại") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Chọn vai trò tài khoản:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = registerRole == "CUSTOMER",
                                onClick = { registerRole = "CUSTOMER" },
                                label = { Text("Shop / Người gửi") }
                            )
                            FilterChip(
                                selected = registerRole == "SHIPPER",
                                onClick = { registerRole = "SHIPPER" },
                                label = { Text("Tài xế Shipper") }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = defaultAddress,
                            onValueChange = { defaultAddress = it },
                            label = { Text("Địa chỉ mặc định") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        PasswordField(password, { password = it }, "Mật khẩu (tối thiểu 6 ký tự)")
                        if (registerRole == "SHIPPER") {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Tài khoản tài xế sau khi đăng ký sẽ ở trạng thái chờ Quản trị viên duyệt trước khi nhận đơn.",
                                fontSize = 11.sp,
                                color = Color(0xFF64748B)
                            )
                        }
                    }

                    FDeliAuthMode.LOGIN -> {
                        OutlinedTextField(
                            value = identifier,
                            onValueChange = { identifier = it },
                            label = { Text("SĐT hoặc Mã TK (SHOP_01 / ADMIN_01 / SHIPPER_01)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        PasswordField(password, { password = it }, "Mật khẩu")
                    }

                    FDeliAuthMode.FORGOT -> {
                        OutlinedTextField(
                            value = identifier,
                            onValueChange = { identifier = it },
                            label = { Text("Số điện thoại hoặc Mã tài khoản") },
                            singleLine = true,
                            enabled = otpSent == null,
                            modifier = Modifier.fillMaxWidth()
                        )
                        otpSent?.let { sent ->
                            sent.demoOtp?.let {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Môi trường demo (SMS mô phỏng) – mã OTP: $it",
                                    fontSize = 12.sp,
                                    color = Color(0xFF7C3AED),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = otp,
                                onValueChange = { v -> otp = v.filter(Char::isDigit).take(6) },
                                label = { Text("Mã OTP (6 số)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            PasswordField(newPassword, { newPassword = it }, "Mật khẩu mới (6–64 ký tự)")
                            Spacer(Modifier.height(8.dp))
                            PasswordField(confirmPassword, { confirmPassword = it }, "Nhập lại mật khẩu mới")
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = {
                        scope.launch {
                            loading = true
                            errorMsg = null
                            infoMsg = null
                            try {
                                when (mode) {
                                    FDeliAuthMode.FORGOT -> {
                                        if (otpSent == null) {
                                            if (identifier.isBlank()) {
                                                errorMsg = "Vui lòng nhập SĐT hoặc mã tài khoản"
                                            } else {
                                                val resp = api.forgotPassword(ForgotPasswordBody(identifier.trim()))
                                                val data = resp.body()?.data
                                                if (resp.isSuccessful && data != null) {
                                                    otpSent = data
                                                    infoMsg = "Đã gửi mã OTP tới ${data.maskedPhone ?: "số điện thoại của bạn"}."
                                                } else {
                                                    errorMsg = resp.errorMessage("Không gửi được mã OTP")
                                                }
                                            }
                                        } else {
                                            val err = AuthRules.validateOtp(otp)
                                                ?: AuthRules.validateNewPassword(newPassword, confirmPassword)
                                            if (err != null) {
                                                errorMsg = err
                                            } else {
                                                val resp = api.resetPassword(
                                                    ResetPasswordBody(identifier.trim(), otp.trim(), newPassword)
                                                )
                                                if (resp.isSuccessful) {
                                                    val pwd = newPassword
                                                    switchMode(FDeliAuthMode.LOGIN)
                                                    password = pwd
                                                    infoMsg = "Đặt lại mật khẩu thành công. Hãy đăng nhập bằng mật khẩu mới."
                                                } else {
                                                    errorMsg = resp.errorMessage("Đặt lại mật khẩu thất bại")
                                                }
                                            }
                                        }
                                    }

                                    FDeliAuthMode.REGISTER -> {
                                        val err = AuthRules.validateRegister(fullName, phone, password)
                                        if (err != null) {
                                            errorMsg = err
                                        } else {
                                            val res = api.register(
                                                RegisterRequest(
                                                    fullName = fullName.trim(),
                                                    phone = phone.trim(),
                                                    password = password,
                                                    role = registerRole,
                                                    defaultAddress = defaultAddress.trim()
                                                )
                                            )
                                            val auth = res.body()?.data
                                            if (res.isSuccessful && auth != null) {
                                                val token = auth.accessToken
                                                if (token.isNullOrBlank()) {
                                                    val registeredPhone = phone.trim()
                                                    switchMode(FDeliAuthMode.LOGIN)
                                                    identifier = registeredPhone
                                                    infoMsg = res.body()?.message
                                                        ?: "Đăng ký thành công. Hồ sơ tài xế đang chờ Quản trị viên duyệt."
                                                } else {
                                                    sessionManager.saveSession(token, auth.user)
                                                    onAuthChanged(auth.user.role)
                                                }
                                            } else {
                                                errorMsg = res.errorMessage("Đăng ký thất bại")
                                            }
                                        }
                                    }

                                    FDeliAuthMode.LOGIN -> {
                                        val res = api.login(LoginRequest(identifier.trim(), password))
                                        val auth = res.body()?.data
                                        if (res.isSuccessful && auth != null && !auth.accessToken.isNullOrBlank()) {
                                            sessionManager.saveSession(auth.accessToken, auth.user)
                                            onAuthChanged(auth.user.role)
                                        } else {
                                            errorMsg = res.errorMessage("Đăng nhập thất bại")
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                errorMsg = "Không kết nối được Gateway: ${e.localizedMessage}"
                            } finally {
                                loading = false
                            }
                        }
                    },
                    enabled = !loading,
                    colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        when {
                            loading -> "Đang xử lý..."
                            mode == FDeliAuthMode.REGISTER -> "Đăng ký & Bắt đầu"
                            mode == FDeliAuthMode.LOGIN -> "Đăng nhập FDeli"
                            otpSent == null -> "Gửi mã OTP"
                            else -> "Đặt lại mật khẩu"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }

                if (mode == FDeliAuthMode.LOGIN) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Điền nhanh tài khoản Demo (Mật khẩu: 123456):",
                        fontSize = 11.sp,
                        color = Color(0xFF64748B),
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { identifier = "SHOP_01"; password = "123456" },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Shop 01", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { identifier = "ADMIN_01"; password = "123456" },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Admin 01", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { identifier = "SHIPPER_01"; password = "123456" },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Shipper 01", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}
