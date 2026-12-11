package vn.ptit.spx.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.*

private val SpxOrange = Color(0xFFEE4D2D)
private val Green = Color(0xFF047857)
private val Red = Color(0xFFBE123C)

private fun remitColor(status: String) = when (status) {
    "CONFIRMED" -> Green
    "REJECTED" -> Red
    else -> Color(0xFFB45309)
}

/** UC22 – Shipper lập phiếu nộp tiền COD đã thu về bưu cục, theo dõi kết quả duyệt. */
@Composable
fun CodTab(api: SpxApiService, refreshKey: Int, onChanged: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<ShipperCodOverview?>(null) }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshKey, reload) {
        error = null
        try {
            val res = api.shipperCod()
            if (res.isSuccessful) data = res.body()?.data else error = res.errorMessage("Không tải được COD")
        } catch (e: Exception) {
            error = "Lỗi mạng: ${e.localizedMessage}"
        }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        item {
            error?.let { Text(it, color = Red, fontSize = 12.sp) }
            val d = data ?: return@item
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniStat("Đang giữ", WaybillUiHelper.formatVnd(d.codHolding), Modifier.weight(1f), SpxOrange)
                MiniStat("Chờ nộp", WaybillUiHelper.formatVnd(d.pendingAmount), Modifier.weight(1f))
            }
        }
        val d = data
        if (d != null) {
            d.activeRemittance?.let { active ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFBEB)), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Phiếu ${active.remittanceCode} đang chờ bưu cục xác nhận", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${active.orderCount} đơn · ${WaybillUiHelper.formatVnd(active.amount)}", fontSize = 12.sp)
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Đơn chờ nộp tiền (${d.pendingOrders.size})", fontWeight = FontWeight.Bold)
                        if (d.pendingOrders.isEmpty()) {
                            Text("Không có khoản COD nào cần nộp.", fontSize = 12.sp, color = Color(0xFF64748B))
                        }
                        d.pendingOrders.forEach { o ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${o.trackingCode} · ${o.receiverName ?: ""}", fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text(WaybillUiHelper.formatVnd(o.codAmount), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("Ghi chú (vd: nộp tại quầy HUB-Q1)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = !busy && d.pendingOrders.isNotEmpty() && d.activeRemittance == null,
                            colors = ButtonDefaults.buttonColors(containerColor = SpxOrange),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        val res = api.remitCod(RemitCodBody(note.trim().ifBlank { null }))
                                        if (res.isSuccessful) {
                                            val r = res.body()?.data
                                            onChanged("Đã lập phiếu ${r?.remittanceCode}: ${WaybillUiHelper.formatVnd(r?.amount ?: 0)} – chờ bưu cục xác nhận")
                                            note = ""
                                            reload++
                                        } else {
                                            error = res.errorMessage("Không nộp được COD")
                                        }
                                    } catch (e: Exception) {
                                        error = "Lỗi mạng: ${e.localizedMessage}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.AccountBalanceWallet, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Nộp ${WaybillUiHelper.formatVnd(d.pendingAmount)} về bưu cục")
                        }
                    }
                }
            }
            item { Text("Lịch sử nộp tiền", fontWeight = FontWeight.Bold) }
            if (d.history.isEmpty()) item { Text("Chưa có phiếu nộp nào.", fontSize = 12.sp, color = Color(0xFF64748B)) }
            items(d.history) { r ->
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(r.remittanceCode, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(WaybillUiHelper.remittanceStatusLabel(r.status), color = remitColor(r.status), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Text("${r.orderCount} đơn · ${WaybillUiHelper.formatVnd(r.amount)} · ${WaybillUiHelper.formatDateTime(r.submittedAt)}", fontSize = 12.sp)
                        r.reviewNote?.takeIf { it.isNotBlank() }?.let { Text("Bưu cục: $it", fontSize = 11.sp, color = Color(0xFF64748B)) }
                    }
                }
            }
        }
    }
}

/** UC23 – Thu nhập & hiệu suất của tài xế theo ngày. */
@Composable
fun StatsTab(api: SpxApiService, refreshKey: Int) {
    var days by remember { mutableIntStateOf(7) }
    var stats by remember { mutableStateOf<ShipperStats?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(days, refreshKey) {
        error = null
        try {
            val res = api.shipperStats(days)
            if (res.isSuccessful) stats = res.body()?.data else error = res.errorMessage("Không tải được thống kê")
        } catch (e: Exception) {
            error = "Lỗi mạng: ${e.localizedMessage}"
        }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7, 14, 30).forEach { d ->
                    FilterChip(selected = days == d, onClick = { days = d }, label = { Text("$d ngày") })
                }
            }
            error?.let { Text(it, color = Red, fontSize = 12.sp) }
        }
        val s = stats ?: return@LazyColumn
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp).fillMaxWidth()) {
                    Text("Thu nhập hôm nay", color = Color(0xFFCBD5E1), fontSize = 12.sp)
                    Text(WaybillUiHelper.formatVnd(s.today.earnings), color = Color(0xFFFDBA74), fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Text(
                        "${s.today.pickups} lấy · ${s.today.delivered} giao · ${s.today.failed} thất bại · thu COD ${WaybillUiHelper.formatVnd(s.today.codCollected)}",
                        color = Color.White,
                        fontSize = 12.sp
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniStat("Tổng $days ngày", WaybillUiHelper.formatVnd(s.totals.earnings), Modifier.weight(1f), SpxOrange)
                MiniStat("Tỷ lệ thành công", WaybillUiHelper.formatPercent(s.totals.successRate), Modifier.weight(1f), Green)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniStat("Đã giao", "${s.totals.delivered}", Modifier.weight(1f))
                MiniStat("Thất bại", "${s.totals.failed}", Modifier.weight(1f))
                MiniStat("TB/ngày", WaybillUiHelper.formatVnd(Math.round(s.totals.averageEarningPerDay)), Modifier.weight(1f))
            }
        }
        item { Text("Thu nhập theo ngày", fontWeight = FontWeight.Bold) }
        val maxEarning = (s.daily.maxOfOrNull { it.earnings } ?: 0L).coerceAtLeast(1L)
        items(s.daily.sortedByDescending { it.date }) { day ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(WaybillUiHelper.shortDate(day.date), fontSize = 12.sp, modifier = Modifier.width(44.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0xFFF1F5F9))
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(day.earnings.toFloat() / maxEarning)
                            .background(SpxOrange)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(WaybillUiHelper.formatVnd(day.earnings), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(92.dp))
            }
        }
    }
}
