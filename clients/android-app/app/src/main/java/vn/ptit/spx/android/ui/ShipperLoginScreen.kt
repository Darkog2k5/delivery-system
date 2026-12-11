package vn.ptit.spx.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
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

private val SpxOrange = Color(0xFFEE4D2D)
private val ErrorRed = Color(0xFFBE123C)
private val SuccessGreen = Color(0xFF047857)

private enum class AuthMode { LOGIN, REGISTER, FORGOT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShipperLoginScreen(
    api: SpxApiService,
    sessionManager: SessionManager,
    onGatewayUrlChanged: (String) -> Unit,
    onLoginSuccess: () -> Unit,
    onBackToTracking: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(AuthMode.LOGIN) }
    var identifier by remember { mutableStateOf("SHIPPER_01") }
    var password by remember { mutableStateOf("123456") }
    var fullName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var infoMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    // UC03 – quên mật khẩu
    var otpSent by remember { mutableStateOf<ForgotPasswordResult?>(null) }
    var otp by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    var showServerDialog by remember { mutableStateOf(false) }
    var gatewayInput by remember { mutableStateOf(sessionManager.getGatewayUrl()) }

    fun switchMode(next: AuthMode) {
        mode = next
        errorMsg = null
        infoMsg = null
        otpSent = null
        otp = ""
        newPassword = ""
        confirmPassword = ""
        // Không để mật khẩu demo đã điền sẵn (bị ẩn) lọt vào hồ sơ đăng ký mới
        if (next == AuthMode.REGISTER) password = ""
    }

    fun run(block: suspend () -> Unit) {
        scope.launch {
            loading = true
            errorMsg = null
            try {
                block()
            } catch (e: Exception) {
                errorMsg = "Lỗi kết nối Gateway: ${e.localizedMessage}"
            } finally {
                loading = false
            }
        }
    }

    fun submitAuth() {
        if (mode == AuthMode.REGISTER) {
            AuthRules.validateRegister(fullName, phone, password)?.let { errorMsg = it; return }
        }
        run {
            infoMsg = null
            val resp = if (mode == AuthMode.REGISTER) {
                api.register(RegisterRequest(fullName.trim(), phone.trim(), password, "SHIPPER"))
            } else {
                api.login(LoginRequest(identifier.trim(), password))
            }
            val outcome = AuthRules.evaluate(
                isSuccessful = resp.isSuccessful,
                data = resp.body()?.data,
                serverMessage = resp.body()?.message,
                errorMessage = if (resp.isSuccessful) "Phản hồi không hợp lệ từ máy chủ" else resp.errorMessage("Thao tác thất bại")
            )
            when (outcome) {
                is AuthOutcome.LoggedIn -> {
                    sessionManager.saveSession(outcome.token, outcome.user)
                    onLoginSuccess()
                }
                is AuthOutcome.PendingApproval -> {
                    // Đăng ký xong: chuyển về tab đăng nhập, điền sẵn SĐT để đăng nhập sau khi được duyệt
                    val registeredPhone = phone.trim()
                    switchMode(AuthMode.LOGIN)
                    identifier = registeredPhone
                    infoMsg = "${outcome.message}. Bạn có thể đăng nhập sau khi được duyệt."
                }
                is AuthOutcome.WrongRole -> errorMsg = outcome.message
                is AuthOutcome.Failed -> errorMsg = outcome.message
            }
        }
    }

    fun requestOtp() {
        if (identifier.isBlank()) { errorMsg = "Vui lòng nhập số điện thoại hoặc mã tài xế"; return }
        run {
            val resp = api.forgotPassword(ForgotPasswordBody(identifier.trim()))
            val data = resp.body()?.data
            if (resp.isSuccessful && data != null) {
                otpSent = data
                infoMsg = "Đã gửi mã OTP tới ${data.maskedPhone ?: "số điện thoại của bạn"} " +
                    "(hiệu lực ${data.expiresInSeconds / 60} phút, sai tối đa ${data.maxAttempts} lần)."
            } else {
                errorMsg = resp.errorMessage("Không gửi được mã OTP")
            }
        }
    }

    fun resetPassword() {
        AuthRules.validateOtp(otp)?.let { errorMsg = it; return }
        AuthRules.validateNewPassword(newPassword, confirmPassword)?.let { errorMsg = it; return }
        run {
            val resp = api.resetPassword(ResetPasswordBody(identifier.trim(), otp.trim(), newPassword))
            if (resp.isSuccessful) {
                val pwd = newPassword
                switchMode(AuthMode.LOGIN)
                password = pwd
                infoMsg = "Đặt lại mật khẩu thành công. Hãy đăng nhập bằng mật khẩu mới."
            } else {
                errorMsg = resp.errorMessage("Đặt lại mật khẩu thất bại")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tài Xế Shipper (UC01–UC03)", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackToTracking) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = { showServerDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Gateway URL", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color(0xFFF8FAFC))
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    if (mode != AuthMode.FORGOT) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = mode == AuthMode.LOGIN,
                                onClick = { switchMode(AuthMode.LOGIN) },
                                label = { Text("Đăng nhập") }
                            )
                            FilterChip(
                                selected = mode == AuthMode.REGISTER,
                                onClick = { switchMode(AuthMode.REGISTER) },
                                label = { Text("Đăng ký Shipper") }
                            )
                        }
                    } else {
                        Text("Quên mật khẩu (UC03)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }

                    Spacer(Modifier.height(10.dp))
                    Text("Gateway: ${sessionManager.getGatewayUrl()}", fontSize = 11.sp, color = Color(0xFF64748B))
                    Spacer(Modifier.height(10.dp))

                    errorMsg?.let {
                        Text(it, color = ErrorRed, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                    }
                    infoMsg?.let {
                        Text(it, color = SuccessGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                    }

                    when (mode) {
                        AuthMode.REGISTER -> {
                            OutlinedTextField(
                                value = fullName,
                                onValueChange = { fullName = it },
                                label = { Text("Họ và tên tài xế") },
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
                            PasswordField(password, { password = it }, "Mật khẩu (tối thiểu 6 ký tự)")
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Sau khi đăng ký, hồ sơ cần Quản trị viên duyệt mới đăng nhập được (UC24).",
                                fontSize = 11.sp,
                                color = Color(0xFF64748B)
                            )
                        }

                        AuthMode.LOGIN -> {
                            OutlinedTextField(
                                value = identifier,
                                onValueChange = { identifier = it },
                                label = { Text("Mã tài xế / SĐT (VD: SHIPPER_01)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            PasswordField(password, { password = it }, "Mật khẩu (Demo: 123456)")
                        }

                        AuthMode.FORGOT -> {
                            OutlinedTextField(
                                value = identifier,
                                onValueChange = { identifier = it },
                                label = { Text("Số điện thoại hoặc mã tài xế") },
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
                            when {
                                mode != AuthMode.FORGOT -> submitAuth()
                                otpSent == null -> requestOtp()
                                else -> resetPassword()
                            }
                        },
                        enabled = !loading,
                        colors = ButtonDefaults.buttonColors(containerColor = SpxOrange),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            when {
                                loading -> "Đang xử lý..."
                                mode == AuthMode.REGISTER -> "Gửi hồ sơ đăng ký"
                                mode == AuthMode.LOGIN -> "Đăng nhập Shipper"
                                otpSent == null -> "Gửi mã OTP"
                                else -> "Đặt lại mật khẩu"
                            }
                        )
                    }

                    when (mode) {
                        AuthMode.LOGIN -> TextButton(onClick = { switchMode(AuthMode.FORGOT) }) {
                            Text("Quên mật khẩu?")
                        }
                        AuthMode.FORGOT -> Row {
                            if (otpSent != null) {
                                TextButton(onClick = { requestOtp() }, enabled = !loading) { Text("Gửi lại mã") }
                            }
                            TextButton(onClick = { switchMode(AuthMode.LOGIN) }) { Text("Quay lại đăng nhập") }
                        }
                        AuthMode.REGISTER -> Unit
                    }
                }
            }
        }
    }

    if (showServerDialog) {
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            title = { Text("Cấu hình API Gateway") },
            text = {
                OutlinedTextField(
                    value = gatewayInput,
                    onValueChange = { gatewayInput = it },
                    label = { Text("URL (Emulator: http://10.0.2.2:8080/)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    sessionManager.saveGatewayUrl(gatewayInput)
                    onGatewayUrlChanged(gatewayInput)
                    showServerDialog = false
                }) {
                    Text("Lưu")
                }
            },
            dismissButton = {
                TextButton(onClick = { showServerDialog = false }) {
                    Text("Hủy")
                }
            }
        )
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
