package vn.ptit.spx.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.PublicTrackingSummary
import vn.ptit.spx.android.data.SpxApiService
import vn.ptit.spx.android.data.TrackingReadModel
import vn.ptit.spx.android.data.errorMessage

private val FDeliOrange = Color(0xFFEE4D2D)

@Composable
fun PublicTrackingScreen(
    api: SpxApiService,
    initialCode: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var trackingCode by remember(initialCode) { mutableStateOf(initialCode ?: "FDL20260501089") }
    var trackingResult by remember { mutableStateOf<TrackingReadModel?>(null) }
    var recentOrders by remember { mutableStateOf<List<PublicTrackingSummary>>(emptyList()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var phoneLast4 by remember { mutableStateOf("") }
    var verifying by remember { mutableStateOf(false) }
    var verifyError by remember { mutableStateOf<String?>(null) }

    fun doVerifyPhone(code: String) {
        if (!Regex("\\d{4}").matches(phoneLast4)) {
            verifyError = "Vui lòng nhập đúng 4 chữ số cuối số điện thoại người nhận"
            return
        }
        scope.launch {
            verifying = true
            verifyError = null
            try {
                val res = api.trackOrderPublic(code, phoneLast4)
                if (res.isSuccessful && res.body()?.data != null) {
                    trackingResult = res.body()!!.data
                } else {
                    verifyError = res.errorMessage("Không xác minh được số điện thoại người nhận")
                }
            } catch (e: Exception) {
                verifyError = "Lỗi kết nối API Gateway: ${e.localizedMessage}"
            } finally {
                verifying = false
            }
        }
    }

    fun doLookup(code: String) {
        val cleaned = code.trim().uppercase()
        if (cleaned.isEmpty()) return
        trackingCode = cleaned
        phoneLast4 = ""
        verifyError = null
        scope.launch {
            loading = true
            errorMsg = null
            try {
                val res = api.trackOrderPublic(cleaned)
                if (res.isSuccessful && res.body()?.data != null) {
                    trackingResult = res.body()!!.data
                } else {
                    trackingResult = null
                    errorMsg = when (res.code()) {
                        404 -> "Không tìm thấy vận đơn '$cleaned'"
                        429 -> res.errorMessage("Bạn tra cứu quá nhiều lần, vui lòng thử lại sau")
                        else -> res.errorMessage("Không tra cứu được vận đơn")
                    }
                }
            } catch (e: Exception) {
                trackingResult = null
                errorMsg = "Lỗi kết nối API Gateway: ${e.localizedMessage}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(initialCode) {
        doLookup(initialCode ?: trackingCode)
        try {
            val recentRes = api.getRecentPublicTracking()
            if (recentRes.isSuccessful) {
                recentOrders = recentRes.body()?.data ?: emptyList()
            }
        } catch (_: Exception) {
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF8FAFC))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Tra cứu hành trình & ngày giao dự kiến FDeli",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = Color(0xFF0F172A)
                    )
                    Text(
                        "Không cần đăng nhập · Hỗ trợ tra cứu toàn quốc Bắc - Trung - Nam",
                        fontSize = 11.sp,
                        color = Color(0xFF64748B)
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = trackingCode,
                        onValueChange = { trackingCode = it },
                        label = { Text("Mã vận đơn FDeli (VD: FDL20260501089)") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = {
                                try {
                                    GmsBarcodeScanning.getClient(context).startScan()
                                        .addOnSuccessListener { bc ->
                                            bc.rawValue?.let { raw ->
                                                val extracted = if (raw.contains("code=")) {
                                                    raw.substringAfter("code=").substringBefore("&")
                                                } else raw
                                                doLookup(extracted)
                                            }
                                        }
                                } catch (_: Exception) {
                                }
                            }) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = "Quét mã")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { doLookup(trackingCode) },
                        enabled = !loading,
                        colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (loading) "Đang tra cứu..." else "Tra cứu vận đơn")
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "FDL20260501089",
                            "FDL20260501010",
                            "FDL20260501011",
                            "FDL20260501001",
                            "FDL999"
                        ).forEach { sample ->
                            AssistChip(
                                onClick = { doLookup(sample) },
                                label = {
                                    Text(
                                        sample,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        errorMsg?.let { msg ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF1F2)),
                    border = BorderStroke(1.dp, Color(0xFFFECDD3)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        msg,
                        color = Color(0xFFBE123C),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        trackingResult?.let { data ->
            val etaRange = WaybillUiHelper.formatEtaRange(
                data.estimatedDeliveryFrom,
                data.estimatedDeliveryTo
            )
            val currentIdx = WaybillUiHelper.statusStepIndex(data.currentStatus)

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                data.trackingCode,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 18.sp
                            )
                            Surface(
                                color = Color(0xFFFFF3EF),
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Text(
                                    WaybillUiHelper.statusLabel(data.currentStatus),
                                    color = FDeliOrange,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        if (etaRange != null) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = Color(0xFFECFDF5),
                                border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = Color(0xFF059669),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "Dự kiến giao: $etaRange",
                                            color = Color(0xFF065F46),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                    if (!data.routeType.isNullOrBlank()) {
                                        Text(
                                            WaybillUiHelper.routeTypeLabel(data.routeType),
                                            color = Color(0xFF047857),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            WaybillUiHelper.STATUS_STEPS.forEachIndexed { idx, (_, label) ->
                                val active = data.currentStatus != "FAILED" && idx <= currentIdx
                                Surface(
                                    color = if (active) Color(0xFFFFF3EF) else Color(0xFFF1F5F9),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        label,
                                        color = if (active) FDeliOrange else Color(0xFF94A3B8),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        val isPublic = WaybillUiHelper.isPublicView(data.detailLevel)
                        Text(
                            "${data.senderDistrict.orEmpty()} → ${data.receiverDistrict.orEmpty()}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        if (!isPublic && (!data.senderName.isNullOrBlank() || !data.receiverName.isNullOrBlank())) {
                            Text(
                                "Gửi: ${data.senderName.orEmpty()} · Nhận: ${data.receiverName.orEmpty()}",
                                fontSize = 12.sp,
                                color = Color(0xFF475569)
                            )
                        } else if (!data.receiverName.isNullOrBlank()) {
                            Text("Người nhận: ${data.receiverName}", fontSize = 12.sp, color = Color(0xFF475569))
                        }
                        if (!isPublic && !data.itemName.isNullOrBlank()) {
                            Text(
                                "Kiện hàng: ${data.itemName} · Hub: ${data.hubCode.orEmpty()}",
                                fontSize = 12.sp,
                                color = Color(0xFF475569)
                            )
                        }
                        if (!data.assignedShipperName.isNullOrBlank()) {
                            Text(
                                "Tài xế: ${data.assignedShipperName}" +
                                    (if (!data.assignedShipperCode.isNullOrBlank()) " (${data.assignedShipperCode})" else ""),
                                fontSize = 12.sp,
                                color = Color(0xFF334155),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            if (isPublic) "Bưu cục: ${data.hubCode.orEmpty()}"
                            else "Phí VC: ${WaybillUiHelper.formatVnd(data.shippingFee)} · COD: ${WaybillUiHelper.formatVnd(data.codAmount)}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = FDeliOrange
                        )
                        if (isPublic) {
                            val verified = WaybillUiHelper.isPhoneVerifiedView(data.detailLevel)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (verified)
                                    "Đã xác minh người nhận: hiển thị tên viết tắt người nhận và tài xế. Người gửi, hàng hóa, tiền thu hộ và địa chỉ chi tiết vẫn được ẩn."
                                else
                                    "Bản tra cứu công khai: tên người nhận, tài xế, người gửi, hàng hóa, tiền thu hộ và địa chỉ chi tiết được ẩn để bảo vệ khách hàng.",
                                fontSize = 11.sp,
                                color = Color(0xFF0369A1)
                            )
                            if (!verified) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Bạn là người nhận? Nhập 4 số cuối SĐT người nhận:",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF0C4A6E)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = phoneLast4,
                                        onValueChange = { v -> phoneLast4 = v.filter { it.isDigit() }.take(4) },
                                        singleLine = true,
                                        placeholder = { Text("••••") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                                        modifier = Modifier.width(110.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Button(
                                        onClick = { doVerifyPhone(data.trackingCode) },
                                        enabled = !verifying && phoneLast4.length == 4,
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0369A1))
                                    ) {
                                        Text(if (verifying) "Đang xác minh..." else "Xác minh", fontSize = 12.sp)
                                    }
                                }
                                verifyError?.let {
                                    Text(it, fontSize = 11.sp, color = Color(0xFFBE123C), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        data.failReason?.takeIf { it.isNotBlank() }?.let { reason ->
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Lý do giao thất bại (${data.deliveryAttempts}/3): $reason",
                                fontSize = 12.sp,
                                color = Color(0xFFBE123C),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (data.currentStatus == "OUT_FOR_DELIVERY") {
                item {
                    ShipperLiveLocationCard(api = api, trackingCode = data.trackingCode)
                }
            }

            val timeline = data.timeline.orEmpty()
            item {
                Text(
                    "Nhật ký hành trình (${timeline.size} mốc)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = Color(0xFF0F172A)
                )
            }

            items(timeline) { evt ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("${evt.title} (${evt.status})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(evt.description.orEmpty(), fontSize = 12.sp, color = Color(0xFF475569))
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${evt.location.orEmpty()} · ${WaybillUiHelper.formatDateTime(evt.occurredAt)}",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                    }
                }
            }
        }

        if (recentOrders.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Vận đơn mẫu gần đây trên hệ thống FDeli",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = Color(0xFF0F172A)
                )
            }
            items(recentOrders.take(6)) { item ->
                val eta = WaybillUiHelper.formatEtaRange(item.estimatedDeliveryFrom, item.estimatedDeliveryTo)
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { doLookup(item.trackingCode) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.trackingCode,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                "${item.senderDistrict} → ${item.receiverDistrict}",
                                fontSize = 11.sp,
                                color = Color(0xFF64748B)
                            )
                            if (eta != null) {
                                Text(
                                    "Dự kiến: $eta",
                                    fontSize = 10.sp,
                                    color = Color(0xFF047857),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Text(
                            WaybillUiHelper.statusLabel(item.currentStatus),
                            color = FDeliOrange,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}
