package vn.ptit.spx.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.NotificationItem
import vn.ptit.spx.android.data.SpxApiService
import vn.ptit.spx.android.data.errorMessage

/** UC15 – Danh sách thông báo của tài xế: đơn mới được gán, đơn bị hủy, kết quả nộp COD... */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(api: SpxApiService, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<NotificationItem>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    suspend fun load() {
        error = null
        try {
            val res = api.myNotifications()
            if (res.isSuccessful) items = res.body()?.data ?: emptyList() else error = res.errorMessage("Không tải được thông báo")
        } catch (e: Exception) {
            error = "Lỗi mạng: ${e.localizedMessage}"
        } finally {
            loading = false
        }
    }
    LaunchedEffect(Unit) { load() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Thông báo (UC15)", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = Color.White) }
                },
                actions = {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                val res = api.markAllNotificationsRead()
                                if (res.isSuccessful) load() else error = res.errorMessage()
                            } catch (e: Exception) {
                                error = "Lỗi mạng: ${e.localizedMessage}"
                            }
                        }
                    }) {
                        Icon(Icons.Default.DoneAll, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(4.dp))
                        Text("Đọc tất cả", color = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0F172A), titleContentColor = Color.White)
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color(0xFFF8FAFC))
                .padding(12.dp)
        ) {
            error?.let { Text(it, color = Color(0xFFBE123C), fontSize = 12.sp) }
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            if (!loading && items.isEmpty()) Text("Chưa có thông báo nào.", color = Color(0xFF64748B))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.notificationId }) { n ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (n.isRead) Color.White else Color(0xFFFFF7ED)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !n.isRead) {
                                scope.launch {
                                    try {
                                        val res = api.markNotificationRead(n.notificationId)
                                        if (res.isSuccessful) {
                                            items = items.map { if (it.notificationId == n.notificationId) it.copy(isRead = true) else it }
                                        }
                                    } catch (e: Exception) {
                                        error = "Lỗi mạng: ${e.localizedMessage}"
                                    }
                                }
                            }
                    ) {
                        Row(Modifier.padding(12.dp)) {
                            if (!n.isRead) {
                                Box(
                                    Modifier
                                        .padding(top = 5.dp, end = 8.dp)
                                        .size(8.dp)
                                        .background(Color(0xFFEE4D2D), CircleShape)
                                )
                            }
                            Column {
                                Text(n.title, fontWeight = if (n.isRead) FontWeight.SemiBold else FontWeight.Bold, fontSize = 13.sp)
                                Text(n.message, fontSize = 12.sp, color = Color(0xFF334155))
                                Text(WaybillUiHelper.formatDateTime(n.createdAt), fontSize = 11.sp, color = Color(0xFF94A3B8))
                            }
                        }
                    }
                }
            }
        }
    }
}
