package vn.ptit.spx.android.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.*

private val Orange = Color(0xFFEE4D2D)
private val Muted = Color(0xFF64748B)

private fun recoveryText(userCode: String, codes: List<String>): String = buildString {
    appendLine("FDeli - Ma khoi phuc mat khau")
    appendLine("Tai khoan: $userCode")
    appendLine()
    codes.forEachIndexed { i, c -> appendLine("${i + 1}. $c") }
    appendLine()
    append("Moi ma chi dung duoc mot lan. Hay cat giu o noi an toan.")
}

/**
 * Hiển thị bộ mã khôi phục một lần duy nhất (sau khi đăng ký hoặc tạo bộ mới).
 * Không đóng được bằng nút Back / chạm ra ngoài cho tới khi người dùng xác nhận đã lưu.
 */
@Composable
fun RecoveryCodesDialog(codes: List<String>, userCode: String, subtitle: String?, onDone: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var saved by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val text = remember(codes) { recoveryText(userCode, codes) }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text("Mã khôi phục mật khẩu", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                subtitle?.let { Text(it, fontSize = 12.sp, color = Muted, fontWeight = FontWeight.SemiBold) }
                Text(
                    "Khi quên mật khẩu, dùng MỘT trong các mã dưới đây để đặt lại. Mỗi mã chỉ dùng một lần. " +
                        "Mã chỉ hiển thị lần này — hãy sao chép hoặc chia sẻ để lưu lại.",
                    fontSize = 12.sp,
                    color = Color(0xFF92400E),
                    modifier = Modifier
                        .background(Color(0xFFFFFBEB), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                )
                codes.chunked(2).forEachIndexed { row, pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEachIndexed { col, code ->
                            Text(
                                "${row * 2 + col + 1}.  $code",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .background(Color(0xFFF1F5F9), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { clipboard.setText(AnnotatedString(text)); copied = true },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (copied) "Đã sao chép" else "Sao chép", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Mã khôi phục FDeli – $userCode")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(send, "Lưu mã khôi phục"))
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Chia sẻ / Lưu", fontSize = 12.sp) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = saved, onCheckedChange = { saved = it })
                    Text("Tôi đã lưu các mã ở nơi an toàn", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDone,
                enabled = saved,
                colors = ButtonDefaults.buttonColors(containerColor = Orange)
            ) { Text("Tiếp tục", fontWeight = FontWeight.Bold) }
        }
    )
}

/** Hồ sơ: xem số mã khôi phục còn lại và tạo bộ mã mới (xác nhận mật khẩu hiện tại). */
@Composable
fun RecoveryCodesCard(api: SpxApiService, userCode: String) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<RecoveryCodesStatus?>(null) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var issued by remember { mutableStateOf<List<String>?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            val res = api.recoveryCodesStatus()
            status = if (res.isSuccessful) res.body()?.data else null
        } catch (_: Exception) {
            status = null
        }
    }
    LaunchedEffect(Unit) { load() }

    fun regenerate() {
        scope.launch {
            busy = true
            error = null
            try {
                val res = api.regenerateRecoveryCodes(RegenerateCodesBody(password))
                val data = res.body()?.data
                if (res.isSuccessful && data != null) {
                    issued = data.codes
                    password = ""
                } else {
                    error = res.errorMessage("Không tạo được bộ mã mới")
                }
            } catch (e: Exception) {
                error = "Lỗi kết nối: ${e.localizedMessage}"
            } finally {
                busy = false
            }
        }
    }

    val remaining = status?.remaining ?: 0
    val total = status?.total ?: 0
    val (statusText, statusColor) = when {
        total == 0 -> "Tài khoản chưa có mã khôi phục. Hãy tạo bộ mã để tự lấy lại mật khẩu khi quên." to Color(0xFFBE123C)
        remaining == 0 -> "Bạn đã dùng hết mã khôi phục. Hãy tạo bộ mã mới." to Color(0xFFBE123C)
        remaining <= 2 -> "Chỉ còn $remaining/$total mã chưa dùng." to Color(0xFFB45309)
        else -> "Còn $remaining/$total mã chưa dùng." to Color(0xFF047857)
    }

    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Mã khôi phục mật khẩu", fontWeight = FontWeight.Bold)
            Text("Dùng khi quên mật khẩu (mục \"Quên MK\" ở màn đăng nhập). Mỗi mã dùng một lần.", fontSize = 11.sp, color = Muted)
            Text(statusText, fontSize = 13.sp, color = statusColor, fontWeight = FontWeight.SemiBold)
            error?.let { Text(it, fontSize = 12.sp, color = Color(0xFFBE123C), fontWeight = FontWeight.SemiBold) }
            PasswordField(password, { password = it }, "Xác nhận mật khẩu hiện tại")
            OutlinedButton(
                onClick = {
                    if (password.isBlank()) { error = "Vui lòng nhập mật khẩu hiện tại"; return@OutlinedButton }
                    if (remaining > 0) confirmReplace = true else regenerate()
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Đang tạo..." else if (total > 0) "Tạo bộ mã mới" else "Tạo mã khôi phục") }
        }
    }

    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text("Tạo bộ mã mới?") },
            text = { Text("Toàn bộ $remaining mã cũ chưa dùng sẽ mất hiệu lực.") },
            confirmButton = {
                TextButton(onClick = { confirmReplace = false; regenerate() }) { Text("Tạo mới", color = Orange) }
            },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text("Hủy") } }
        )
    }

    issued?.let { codes ->
        RecoveryCodesDialog(codes, userCode, "Bộ mã mới đã thay thế bộ cũ") {
            issued = null
            scope.launch { load() }
        }
    }
}
