package vn.ptit.spx.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.*

private val FDeliOrange = Color(0xFFEE4D2D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDashboardScreen(
    api: SpxApiService,
    sessionManager: SessionManager,
    onRequireAdminLogin: () -> Unit,
    onOpenTracking: (String) -> Unit
) {
    val role = sessionManager.getRole()
    if (sessionManager.getToken().isNullOrBlank() || role != "ROLE_ADMIN") {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFF8FAFC))
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("FDeli Master Dashboard Điều Phối", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Phân hệ này yêu cầu quyền Quản trị viên (ADMIN_01 / 123456) để giám sát bưu cục Hub toàn quốc, gán tài xế và xem thông số mô hình AI ETA.",
                fontSize = 13.sp,
                color = Color(0xFF64748B)
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRequireAdminLogin,
                colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange)
            ) {
                Text("Đăng nhập tài khoản Admin")
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    var dashboard by remember { mutableStateOf<DispatchDashboardData?>(null) }
    var etaMetrics by remember { mutableStateOf<EtaMetricsData?>(null) }
    var statusFilter by remember { mutableStateOf("ALL") }
    var searchTerm by remember { mutableStateOf("") }
    var selectedShipperMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showAiDetails by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var toastMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var autoSettings by remember { mutableStateOf<AutoAssignSettings?>(null) }
    var autoPreview by remember { mutableStateOf<AutoAssignResult?>(null) }
    var autoBusy by remember { mutableStateOf(false) }
    var confirmEnableAuto by remember { mutableStateOf(false) }

    fun loadAll() {
        scope.launch {
            loading = true
            errorMsg = null
            try {
                val dashRes = api.getDispatchDashboard(
                    status = statusFilter,
                    search = searchTerm.takeIf { it.isNotBlank() }
                )
                if (dashRes.isSuccessful) {
                    dashboard = dashRes.body()?.data
                } else {
                    errorMsg = dashRes.body()?.message ?: "Không tải được Dashboard"
                }
            } catch (e: Exception) {
                errorMsg = "Lỗi kết nối: ${e.localizedMessage}"
            } finally {
                loading = false
            }

            try {
                val mRes = api.getEtaMetrics()
                if (mRes.isSuccessful) etaMetrics = mRes.body()?.data
            } catch (_: Exception) {
            }

            try {
                val sRes = api.getAutoAssignSettings()
                if (sRes.isSuccessful) autoSettings = sRes.body()?.data
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(statusFilter) {
        loadAll()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF8FAFC))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Master Dashboard Điều Phối", fontWeight = FontWeight.Black, fontSize = 17.sp)
                    Text("Giám sát Hub toàn quốc · Gán đơn · AI ETA Metrics", fontSize = 11.sp, color = Color(0xFF64748B))
                }
                IconButton(onClick = { loadAll() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Đồng bộ")
                }
            }
        }

        errorMsg?.let {
            item { Text(it, color = Color(0xFFBE123C), fontWeight = FontWeight.Bold, fontSize = 12.sp) }
        }
        toastMsg?.let {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFECFDF5)),
                    border = BorderStroke(1.dp, Color(0xFFA7F3D0))
                ) {
                    Text(it, color = Color(0xFF065F46), fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                }
            }
        }

        dashboard?.let { dash ->
            // KPI Summary
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiSmallCard("Tổng đơn", "${dash.summary.totalOrders}", Color(0xFF0F172A), Modifier.weight(1f))
                        KpiSmallCard("Chờ gán", "${dash.summary.byStatus["CREATED"] ?: 0}", Color(0xFFB45309), Modifier.weight(1f))
                        KpiSmallCard("Thành công", "${dash.summary.byStatus["DELIVERED"] ?: 0}", Color(0xFF047857), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiSmallCard("Shipper Online", "${dash.summary.onlineShippers}/${dash.summary.totalShippers}", Color(0xFF0369A1), Modifier.weight(1f))
                        KpiSmallCard("Tổng giá trị COD", WaybillUiHelper.formatVnd(dash.summary.totalCodAmount), FDeliOrange, Modifier.weight(1.4f))
                    }
                }
            }

            // AI ETA Metrics Card
            etaMetrics?.let { m ->
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Mô hình AI Dự báo ETA", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF065F46))
                                    Text(m.algorithm, fontSize = 11.sp, color = Color(0xFF475569))
                                }
                                TextButton(onClick = { showAiDetails = !showAiDetails }) {
                                    Text(if (showAiDetails) "Thu gọn" else "Chi tiết", fontSize = 11.sp)
                                }
                            }

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MetricBadge("MAE: ${m.metrics.maeHours}h")
                                MetricBadge("RMSE: ${m.metrics.rmseHours}h")
                                MetricBadge("R²: ${m.metrics.r2Score}")
                                MetricBadge("Đúng khoảng ngày: ${String.format("%.1f", m.metrics.dayWindowCoverageRate * 100)}%")
                            }

                            if (showAiDetails) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Tập dữ liệu: ${m.datasetSummary.totalSamples} đơn mô phỏng (${m.datasetSummary.scope})",
                                    fontSize = 11.sp,
                                    color = Color(0xFF64748B)
                                )
                                Spacer(Modifier.height(6.dp))
                                m.featureImportance.take(5).forEach { fi ->
                                    Column(modifier = Modifier.padding(vertical = 2.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(fi.label, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                            Text("${fi.percentage}%", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                        LinearProgressIndicator(
                                            progress = { (fi.percentage.toFloat() / 100f).coerceIn(0.03f, 1f) },
                                            color = Color(0xFF10B981),
                                            trackColor = Color(0xFFE2E8F0),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Hubs & Shippers Overview
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Đội ngũ Tài xế (${dash.shippers.size}) & Mạng lưới Hub (${dash.hubs.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        dash.shippers.forEach { s ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${s.shipperCode} · ${s.fullName} (${s.hubCode})", fontSize = 12.sp)
                                Text(
                                    if (s.isOnline) "ONLINE (${s.activeOrdersCount} đơn)" else "OFFLINE",
                                    color = if (s.isOnline) Color(0xFF059669) else Color(0xFF64748B),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            // UC26+: Auto-Assign Panel (đối xứng với Web AutoAssignPanel)
            item {
                val pendingCount = dash.summary.byStatus["CREATED"] ?: 0
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F3FF)),
                    border = BorderStroke(1.dp, Color(0xFFDDD6FE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Điều phối tự động", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF0F172A))
                        Text(
                            "Gợi ý tài xế ONLINE cùng bưu cục, giữ ít đơn nhất, gần điểm lấy nhất (tối đa ${autoSettings?.maxActiveOrders ?: 20} đơn/tài xế).",
                            fontSize = 11.sp,
                            color = Color(0xFF475569)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    val s = autoSettings ?: return@Button
                                    if (!s.enabled) {
                                        confirmEnableAuto = true
                                    } else {
                                        scope.launch {
                                            autoBusy = true
                                            errorMsg = null
                                            try {
                                                val res = api.updateAutoAssignSettings(UpdateAutoAssignSettingsBody(enabled = false))
                                                if (res.isSuccessful) {
                                                    autoSettings = res.body()?.data
                                                    autoPreview = null
                                                    toastMsg = "Đã TẮT tự động gán đơn mới."
                                                } else {
                                                    errorMsg = res.body()?.message ?: "Không cập nhật được cấu hình"
                                                }
                                            } catch (e: Exception) {
                                                errorMsg = "Lỗi kết nối: ${e.localizedMessage}"
                                            } finally {
                                                autoBusy = false
                                            }
                                        }
                                    }
                                },
                                enabled = autoSettings != null && !autoBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (autoSettings?.enabled == true) Color(0xFF059669) else Color(0xFF475569)
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    if (autoSettings?.enabled == true) "Tự động: BẬT" else "Tự động: TẮT",
                                    fontSize = 11.sp
                                )
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        autoBusy = true
                                        errorMsg = null
                                        toastMsg = null
                                        try {
                                            val res = api.previewAutoAssign()
                                            if (res.isSuccessful) {
                                                autoPreview = res.body()?.data
                                            } else {
                                                errorMsg = res.body()?.message ?: "Không tải được gợi ý gán"
                                            }
                                        } catch (e: Exception) {
                                            errorMsg = "Lỗi kết nối: ${e.localizedMessage}"
                                        } finally {
                                            autoBusy = false
                                        }
                                    }
                                },
                                enabled = !autoBusy && pendingCount > 0,
                                colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Gợi ý gán ($pendingCount)", fontSize = 11.sp)
                            }
                        }

                        autoPreview?.let { prev ->
                            HorizontalDivider(color = Color(0xFFDDD6FE))
                            Text(
                                "${prev.totalOrders} đơn chờ · ${prev.assignable} gán được" +
                                    if (prev.unassignable > 0) " · ${prev.unassignable} chưa có tài xế" else "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF1E293B)
                            )
                            prev.items.forEach { item ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color.White, RoundedCornerShape(8.dp))
                                        .padding(8.dp)
                                ) {
                                    Text(
                                        "${item.trackingCode} (${item.hubCode}) → ${item.shipperCode?.let { "$it · ${item.shipperName}" } ?: "Không gán được"}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (item.shipperCode != null) Color(0xFF0F172A) else Color(0xFFBE123C)
                                    )
                                    Text(item.reason, fontSize = 10.sp, color = Color(0xFF64748B))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { autoPreview = null },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Bỏ qua", fontSize = 12.sp)
                                }
                                Button(
                                    onClick = {
                                        val codes = prev.items.filter { !it.shipperCode.isNullOrBlank() }.map { it.trackingCode }
                                        scope.launch {
                                            autoBusy = true
                                            errorMsg = null
                                            try {
                                                val res = api.runAutoAssign(AutoAssignRequestBody(trackingCodes = codes))
                                                if (res.isSuccessful) {
                                                    val body = res.body()?.data
                                                    autoPreview = null
                                                    toastMsg = "Đã tự động gán ${body?.assigned ?: 0}/${codes.size} đơn."
                                                    loadAll()
                                                } else {
                                                    errorMsg = res.body()?.message ?: "Tự động gán thất bại"
                                                }
                                            } catch (e: Exception) {
                                                errorMsg = "Lỗi kết nối: ${e.localizedMessage}"
                                            } finally {
                                                autoBusy = false
                                            }
                                        }
                                    },
                                    enabled = !autoBusy && prev.assignable > 0,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Xác nhận gán ${prev.assignable} đơn", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            // Status Filter & Search
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("ALL", "CREATED", "WAITING_FOR_PICKUP", "IN_TRANSIT", "OUT_FOR_DELIVERY", "DELIVERED", "FAILED").forEach { st ->
                            FilterChip(
                                selected = statusFilter == st,
                                onClick = { statusFilter = st },
                                label = { Text(if (st == "ALL") "Tất cả" else WaybillUiHelper.statusLabel(st), fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = searchTerm,
                            onValueChange = { searchTerm = it },
                            label = { Text("Tìm mã FDL..., tên khách...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { loadAll() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A))
                        ) {
                            Text("Lọc")
                        }
                    }
                }
            }

            // Orders List with Shipper Assignment
            items(dash.orders) { order ->
                val canAssign = order.orderStatus == "CREATED" ||
                    (order.orderStatus == "FAILED" && order.deliveryAttempts < 3)
                val eta = WaybillUiHelper.formatEtaRange(order.estimatedDeliveryFrom, order.estimatedDeliveryTo)
                var shipperMenuOpen by remember { mutableStateOf(false) }
                val chosenShipper = selectedShipperMap[order.trackingCode]
                    ?: dash.shippers.firstOrNull()?.shipperCode
                    ?: "SHIPPER_01"

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                order.trackingCode,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                            Text(
                                WaybillUiHelper.statusLabel(order.orderStatus),
                                color = FDeliOrange,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Text("${order.senderDistrict} → ${order.receiverDistrict} (${order.hubCode})", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text("Nhận: ${order.receiverName} (${order.receiverPhone}) · ${order.itemName}", fontSize = 12.sp, color = Color(0xFF475569))
                        if (eta != null) {
                            Text("Dự kiến giao: $eta", fontSize = 11.sp, color = Color(0xFF047857), fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "COD: ${WaybillUiHelper.formatVnd(order.codAmount)} · Tài xế: ${order.assignedShipperCode ?: "Chưa gán"}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = FDeliOrange
                        )
                        order.failReason?.let {
                            Text("Lỗi: $it", fontSize = 11.sp, color = Color(0xFFBE123C))
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (canAssign) {
                                Box(modifier = Modifier.weight(1f)) {
                                    OutlinedButton(
                                        onClick = { shipperMenuOpen = true },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(chosenShipper, fontSize = 11.sp)
                                    }
                                    DropdownMenu(
                                        expanded = shipperMenuOpen,
                                        onDismissRequest = { shipperMenuOpen = false }
                                    ) {
                                        dash.shippers.forEach { s ->
                                            DropdownMenuItem(
                                                text = { Text("${s.shipperCode} - ${s.fullName} (${s.hubCode})", fontSize = 12.sp) },
                                                onClick = {
                                                    selectedShipperMap = selectedShipperMap + (order.trackingCode to s.shipperCode)
                                                    shipperMenuOpen = false
                                                }
                                            )
                                        }
                                    }
                                }
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val res = api.assignShipper(AssignShipperBody(order.trackingCode, chosenShipper))
                                            if (res.isSuccessful) {
                                                toastMsg = "Đã gán ${order.trackingCode} cho $chosenShipper"
                                                loadAll()
                                            } else {
                                                errorMsg = res.body()?.message ?: "Gán đơn thất bại"
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange)
                                ) {
                                    Text("Gán đơn", fontSize = 12.sp)
                                }
                            }
                            OutlinedButton(onClick = { onOpenTracking(order.trackingCode) }) {
                                Text("Xem", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmEnableAuto) {
        AlertDialog(
            onDismissRequest = { confirmEnableAuto = false },
            title = { Text("Bật tự động gán đơn mới?") },
            text = {
                Text(
                    "Mọi đơn mới sẽ được gán ngay cho tài xế ONLINE cùng bưu cục (ít đơn nhất, gần nhất), " +
                        "và các đơn đang chờ cũng sẽ được gán luôn. Tiếp tục?",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmEnableAuto = false
                        scope.launch {
                            autoBusy = true
                            errorMsg = null
                            try {
                                val res = api.updateAutoAssignSettings(UpdateAutoAssignSettingsBody(enabled = true))
                                if (res.isSuccessful) {
                                    val next = res.body()?.data
                                    autoSettings = next
                                    autoPreview = null
                                    val now = next?.assignedNow ?: 0
                                    toastMsg = "Đã BẬT tự động gán đơn mới" + if (now > 0) ", vừa gán $now đơn đang chờ." else "."
                                    loadAll()
                                } else {
                                    errorMsg = res.body()?.message ?: "Không bật được tự động gán"
                                }
                            } catch (e: Exception) {
                                errorMsg = "Lỗi kết nối: ${e.localizedMessage}"
                            } finally {
                                autoBusy = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                ) {
                    Text("Bật tự động")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEnableAuto = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun KpiSmallCard(title: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(title, fontSize = 10.sp, color = Color(0xFF64748B))
            Text(value, fontSize = 15.sp, fontWeight = FontWeight.Black, color = valueColor)
        }
    }
}

@Composable
private fun MetricBadge(text: String) {
    Surface(
        color = Color(0xFFECFDF5),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text,
            color = Color(0xFF065F46),
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
