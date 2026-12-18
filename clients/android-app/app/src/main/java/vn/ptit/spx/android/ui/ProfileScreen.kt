package vn.ptit.spx.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.*

/** UC04 – Hồ sơ cá nhân của tài xế: cập nhật họ tên, email, địa chỉ và đổi mật khẩu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(api: SpxApiService, sessionManager: SessionManager, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf<UserDto?>(null) }
    var fullName by remember { mutableStateOf(sessionManager.getFullName().orEmpty()) }
    var email by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }

    fun run(block: suspend () -> Unit) {
        scope.launch {
            loading = true
            error = null
            info = null
            try {
                block()
            } catch (e: Exception) {
                error = "Lỗi kết nối: ${e.localizedMessage}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        run {
            val res = api.me()
            val me = res.body()?.data
            if (res.isSuccessful && me != null) {
                user = me
                fullName = me.fullName
                email = me.email.orEmpty()
                address = me.defaultAddress.orEmpty()
            } else {
                error = res.errorMessage("Không tải được hồ sơ")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Hồ sơ cá nhân", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0F172A), titleContentColor = Color.White)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color(0xFFF8FAFC))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            error?.let { Text(it, color = Color(0xFFBE123C), fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
            info?.let { Text(it, color = Color(0xFF047857), fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }

            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Thông tin tài khoản", fontWeight = FontWeight.Bold)
                    Text(
                        "Mã: ${user?.userCode ?: sessionManager.getUserCode().orEmpty()} · SĐT: ${user?.phone ?: "—"} · Bưu cục: ${user?.hubCode ?: "—"}",
                        fontSize = 12.sp,
                        color = Color(0xFF64748B)
                    )
                    Text("SĐT và bưu cục do Quản trị viên quản lý.", fontSize = 11.sp, color = Color(0xFF94A3B8))
                    OutlinedTextField(fullName, { fullName = it }, label = { Text("Họ và tên") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        email, { email = it }, label = { Text("Email (không bắt buộc)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(address, { address = it }, label = { Text("Địa chỉ") }, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            if (fullName.trim().length < 2) { error = "Họ tên phải từ 2 ký tự"; return@Button }
                            run {
                                val res = api.updateProfile(UpdateProfileBody(fullName.trim(), email.trim().ifBlank { null }, address.trim().ifBlank { null }))
                                val auth = res.body()?.data
                                if (res.isSuccessful && auth != null) {
                                    // Server cấp JWT mới (họ tên nằm trong token)
                                    auth.accessToken?.let { sessionManager.saveSession(it, auth.user) }
                                    user = auth.user
                                    info = "Đã cập nhật hồ sơ"
                                } else {
                                    error = res.errorMessage("Cập nhật hồ sơ thất bại")
                                }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (loading) "Đang lưu..." else "Lưu thông tin") }
                }
            }

            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Đổi mật khẩu", fontWeight = FontWeight.Bold)
                    PasswordField(currentPassword, { currentPassword = it }, "Mật khẩu hiện tại")
                    PasswordField(newPassword, { newPassword = it }, "Mật khẩu mới (6–64 ký tự)")
                    PasswordField(confirmPassword, { confirmPassword = it }, "Nhập lại mật khẩu mới")
                    OutlinedButton(
                        onClick = {
                            if (currentPassword.isBlank()) { error = "Vui lòng nhập mật khẩu hiện tại"; return@OutlinedButton }
                            AuthRules.validateNewPassword(newPassword, confirmPassword)?.let { error = it; return@OutlinedButton }
                            run {
                                val res = api.changePassword(ChangePasswordBody(currentPassword, newPassword))
                                if (res.isSuccessful) {
                                    currentPassword = ""; newPassword = ""; confirmPassword = ""
                                    info = "Đã đổi mật khẩu"
                                } else {
                                    error = res.errorMessage("Đổi mật khẩu thất bại")
                                }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Đổi mật khẩu") }
                }
            }

            RecoveryCodesCard(api, user?.userCode ?: sessionManager.getUserCode().orEmpty())
        }
    }
}
