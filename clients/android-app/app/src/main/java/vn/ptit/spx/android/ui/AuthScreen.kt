package vn.ptit.spx.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.*

private val FDeliOrange = Color(0xFFEE4D2D)

@Composable
fun AuthScreen(
    api: SpxApiService,
    sessionManager: SessionManager,
    currentRole: String?,
    onAuthChanged: (String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var isRegister by remember { mutableStateOf(false) }
    var identifier by remember { mutableStateOf("SHOP_01") }
    var password by remember { mutableStateOf("123456") }
    var fullName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var registerRole by remember { mutableStateOf("CUSTOMER") }
    var defaultAddress by remember { mutableStateOf("120 Lê Lợi, Quận 1, TP. Hồ Chí Minh") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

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
                    Spacer(Modifier.height(14.dp))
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
                    "Đăng nhập hoặc đăng ký cho mọi vai trò: Chủ Shop, Quản trị Admin, Tài xế Shipper",
                    fontSize = 11.sp,
                    color = Color(0xFF64748B)
                )
                Spacer(Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isRegister,
                        onClick = { isRegister = false; errorMsg = null },
                        label = { Text("Đăng nhập") }
                    )
                    FilterChip(
                        selected = isRegister,
                        onClick = { isRegister = true; errorMsg = null },
                        label = { Text("Đăng ký tài khoản") }
                    )
                }

                Spacer(Modifier.height(10.dp))

                errorMsg?.let {
                    Text(
                        it,
                        color = Color(0xFFBE123C),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                }

                if (isRegister) {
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
                } else {
                    OutlinedTextField(
                        value = identifier,
                        onValueChange = { identifier = it },
                        label = { Text("SĐT hoặc Mã TK (SHOP_01 / ADMIN_01 / SHIPPER_01)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Mật khẩu") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = {
                        scope.launch {
                            loading = true
                            errorMsg = null
                            try {
                                val res = if (isRegister) {
                                    api.register(
                                        RegisterRequest(
                                            fullName = fullName.trim(),
                                            phone = phone.trim(),
                                            password = password,
                                            role = registerRole,
                                            defaultAddress = defaultAddress.trim()
                                        )
                                    )
                                } else {
                                    api.login(LoginRequest(identifier.trim(), password))
                                }
                                val auth = res.body()?.data
                                if (res.isSuccessful && auth != null) {
                                    sessionManager.saveSession(auth.accessToken, auth.user)
                                    onAuthChanged(auth.user.role)
                                } else {
                                    errorMsg = res.body()?.message ?: "Xác thực thất bại (HTTP ${res.code()})"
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
                        if (loading) "Đang xử lý..."
                        else if (isRegister) "Đăng ký & Bắt đầu"
                        else "Đăng nhập FDeli",
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!isRegister) {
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
