package vn.ptit.spx.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.*

private val FDeliOrange = Color(0xFFEE4D2D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShopPortalScreen(
    api: SpxApiService,
    sessionManager: SessionManager,
    onRequireLogin: () -> Unit,
    onOpenTracking: (String) -> Unit
) {
    val token = sessionManager.getToken()
    if (token.isNullOrBlank()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFF8FAFC))
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Cổng Chủ Shop / Người Gửi Hàng FDeli", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Vui lòng đăng nhập tài khoản Shop (VD: SHOP_01 / 123456) để tạo vận đơn toàn quốc, xem dự báo ngày giao và in tem nhiệt A6.",
                fontSize = 13.sp,
                color = Color(0xFF64748B)
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRequireLogin,
                colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange)
            ) {
                Text("Đi tới Đăng nhập")
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    var locations by remember { mutableStateOf<List<DistrictLocation>>(emptyList()) }
    var orders by remember { mutableStateOf<List<OrderItem>>(emptyList()) }
    var feePreview by remember { mutableStateOf<FeeCalculationResult?>(null) }
    var etaPreview by remember { mutableStateOf<EtaPredictionResult?>(null) }
    var activeLabel by remember { mutableStateOf<OrderLabel?>(null) }

    var senderDistrict by remember { mutableStateOf("Quận 1") }
    var senderAddress by remember { mutableStateOf(sessionManager.getDefaultAddress() ?: "120 Lê Lợi") }
    var receiverDistrict by remember { mutableStateOf("TP. Thủ Đức") }
    var receiverName by remember { mutableStateOf("Nguyễn Thị Lan") }
    var receiverPhone by remember { mutableStateOf("0909888777") }
    var receiverAddress by remember { mutableStateOf("180 Võ Văn Ngân") }
    var itemName by remember { mutableStateOf("Áo sơ mi Linen cao cấp") }
    var weightText by remember { mutableStateOf("2500") }
    var lengthText by remember { mutableStateOf("30") }
    var widthText by remember { mutableStateOf("20") }
    var heightText by remember { mutableStateOf("15") }
    var codText by remember { mutableStateOf("500000") }
    var note by remember { mutableStateOf("Giao giờ hành chính, cho kiểm hàng") }

    var senderMenuExpanded by remember { mutableStateOf(false) }
    var receiverMenuExpanded by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var successMsg by remember { mutableStateOf<String?>(null) }

    fun loadOrders() {
        scope.launch {
            try {
                val res = api.getMyOrders()
                if (res.isSuccessful) {
                    orders = res.body()?.data ?: emptyList()
                }
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            val locRes = api.getLocations()
            if (locRes.isSuccessful) {
                locations = locRes.body()?.data ?: emptyList()
            }
        } catch (_: Exception) {
        }
        loadOrders()
    }

    LaunchedEffect(senderAddress, senderDistrict, receiverAddress, receiverDistrict, weightText, lengthText, widthText, heightText) {
        val wGram = weightText.toIntOrNull() ?: 0
        if (wGram <= 0) {
            feePreview = null
            etaPreview = null
            return@LaunchedEffect
        }
        delay(450)
        val l = lengthText.toDoubleOrNull() ?: 10.0
        val w = widthText.toDoubleOrNull() ?: 10.0
        val h = heightText.toDoubleOrNull() ?: 10.0
        try {
            val feeRes = api.calculateFee(
                CalculateFeeRequest(senderDistrict, receiverDistrict, wGram, l, w, h, senderAddress, receiverAddress)
            )
            if (feeRes.isSuccessful) feePreview = feeRes.body()?.data
        } catch (_: Exception) {
        }
        try {
            val etaRes = api.predictEta(
                EtaPredictRequest(senderDistrict, receiverDistrict, wGram, l, w, h, feePreview?.distanceKm?.takeIf { it > 0 })
            )
            if (etaRes.isSuccessful) etaPreview = etaRes.body()?.data
        } catch (_: Exception) {
        }
    }

    val totalCod = orders.sumOf { it.codAmount }
    val locOptions = if (locations.isNotEmpty()) locations else listOf(
        DistrictLocation("Quận 1", "TP. Hồ Chí Minh", "NAM"),
        DistrictLocation("TP. Thủ Đức", "TP. Hồ Chí Minh", "NAM"),
        DistrictLocation("Hoàn Kiếm - Hà Nội", "Hà Nội", "BAC")
    )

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
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Tổng COD của Shop", fontSize = 11.sp, color = Color(0xFF64748B))
                        Text(
                            WaybillUiHelper.formatVnd(totalCod),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black,
                            color = FDeliOrange
                        )
                    }
                }
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Số đơn đã tạo", fontSize = 11.sp, color = Color(0xFF64748B))
                        Text(
                            "${orders.size} vận đơn",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
            }
        }

        errorMsg?.let {
            item {
                Text(it, color = Color(0xFFBE123C), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
        successMsg?.let {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFECFDF5)),
                    border = BorderStroke(1.dp, Color(0xFFA7F3D0))
                ) {
                    Text(
                        it,
                        color = Color(0xFF065F46),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Tạo vận đơn mới (Toàn quốc)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(10.dp))

                    // Sender Location Dropdown
                    ExposedDropdownMenuBox(
                        expanded = senderMenuExpanded,
                        onExpandedChange = { senderMenuExpanded = !senderMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = senderDistrict,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Khu vực lấy hàng (Shop)") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = senderMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = senderMenuExpanded,
                            onDismissRequest = { senderMenuExpanded = false }
                        ) {
                            locOptions.forEach { loc ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${loc.district} (${WaybillUiHelper.regionLabel(loc.region)})", fontSize = 12.sp)
                                    },
                                    onClick = {
                                        senderDistrict = loc.district
                                        senderMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = senderAddress,
                        onValueChange = { senderAddress = it },
                        label = { Text("Địa chỉ lấy chi tiết") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = receiverName,
                            onValueChange = { receiverName = it },
                            label = { Text("Tên người nhận") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = receiverPhone,
                            onValueChange = { receiverPhone = it },
                            label = { Text("SĐT nhận") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    // Receiver Location Dropdown
                    ExposedDropdownMenuBox(
                        expanded = receiverMenuExpanded,
                        onExpandedChange = { receiverMenuExpanded = !receiverMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = receiverDistrict,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Khu vực / Tỉnh thành giao hàng") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = receiverMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = receiverMenuExpanded,
                            onDismissRequest = { receiverMenuExpanded = false }
                        ) {
                            locOptions.forEach { loc ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${loc.district} (${WaybillUiHelper.regionLabel(loc.region)})", fontSize = 12.sp)
                                    },
                                    onClick = {
                                        receiverDistrict = loc.district
                                        receiverMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = receiverAddress,
                        onValueChange = { receiverAddress = it },
                        label = { Text("Địa chỉ giao chi tiết") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = itemName,
                        onValueChange = { itemName = it },
                        label = { Text("Tên hàng hóa / Kiện hàng") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = weightText,
                            onValueChange = { weightText = it },
                            label = { Text("KL (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1.2f)
                        )
                        OutlinedTextField(
                            value = lengthText,
                            onValueChange = { lengthText = it },
                            label = { Text("Dài") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = widthText,
                            onValueChange = { widthText = it },
                            label = { Text("Rộng") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { heightText = it },
                            label = { Text("Cao") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = codText,
                            onValueChange = { codText = it },
                            label = { Text("Tiền COD (VNĐ)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("Ghi chú") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Live AI ETA Card
                    etaPreview?.let { eta ->
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = Color(0xFFECFDF5),
                            border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = Color(0xFF059669),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            "Thời gian giao hàng dự kiến",
                                            color = Color(0xFF065F46),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Text(
                                        eta.routeTypeLabel,
                                        color = Color(0xFF047857),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Dự kiến nhận: ${eta.displayRange}",
                                    color = Color(0xFF064E3B),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 15.sp
                                )
                                Text(
                                    "Khoảng ~${eta.minHours}h – ${eta.maxHours}h · Hub: ${eta.originHubCode} → ${eta.destinationHubCode}",
                                    color = Color(0xFF047857),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    // Live Fee Breakdown
                    feePreview?.let { fee ->
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = Color(0xFFFFF3EF),
                            border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Ước tính cước tự động", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text(
                                        WaybillUiHelper.formatVnd(fee.shippingFee),
                                        color = FDeliOrange,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 15.sp
                                    )
                                }
                                Text(
                                    "Khoảng cách: ${fee.distanceKm} km · KL tính cước: ${fee.chargeableWeightGram} g",
                                    fontSize = 11.sp,
                                    color = Color(0xFF475569)
                                )
                                fee.warnings.orEmpty().forEach { warning ->
                                    Spacer(Modifier.height(6.dp))
                                    Text(warning, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF92400E))
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                submitting = true
                                errorMsg = null
                                successMsg = null
                                try {
                                    val res = api.createOrder(
                                        CreateOrderRequest(
                                            senderName = sessionManager.getFullName(),
                                            senderPhone = sessionManager.getPhone(),
                                            senderAddress = senderAddress.trim(),
                                            senderDistrict = senderDistrict,
                                            receiverName = receiverName.trim(),
                                            receiverPhone = receiverPhone.trim(),
                                            receiverAddress = receiverAddress.trim(),
                                            receiverDistrict = receiverDistrict,
                                            itemName = itemName.trim(),
                                            actualWeightGram = weightText.toIntOrNull() ?: 1000,
                                            lengthCm = lengthText.toDoubleOrNull() ?: 10.0,
                                            widthCm = widthText.toDoubleOrNull() ?: 10.0,
                                            heightCm = heightText.toDoubleOrNull() ?: 10.0,
                                            codAmount = codText.toLongOrNull() ?: 0L,
                                            note = note.trim()
                                        )
                                    )
                                    val created = res.body()?.data
                                    if (res.isSuccessful && created != null) {
                                        val eta = WaybillUiHelper.formatEtaRange(
                                            created.estimatedDeliveryFrom,
                                            created.estimatedDeliveryTo
                                        )
                                        successMsg = "Tạo thành công ${created.trackingCode}" +
                                            (if (eta != null) " · Dự kiến giao: $eta" else "")
                                        loadOrders()
                                        val labelRes = api.getOrderLabel(created.trackingCode)
                                        if (labelRes.isSuccessful) {
                                            activeLabel = labelRes.body()?.data
                                        }
                                    } else {
                                        errorMsg = res.body()?.message ?: "Không tạo được vận đơn (HTTP ${res.code()})"
                                    }
                                } catch (e: Exception) {
                                    errorMsg = "Lỗi kết nối: ${e.localizedMessage}"
                                } finally {
                                    submitting = false
                                }
                            }
                        },
                        enabled = !submitting,
                        colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (submitting) "Đang tạo vận đơn..." else "Tạo Vận Đơn & Mở Tem A6",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Danh sách vận đơn đã gửi (${orders.size})", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                IconButton(onClick = { loadOrders() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Làm mới")
                }
            }
        }

        items(orders) { order ->
            val eta = WaybillUiHelper.formatEtaRange(order.estimatedDeliveryFrom, order.estimatedDeliveryTo)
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
                    Text(
                        "${order.senderDistrict} → ${order.receiverDistrict}",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                    Text(
                        "Nhận: ${order.receiverName} (${order.receiverPhone}) · ${order.itemName}",
                        fontSize = 12.sp,
                        color = Color(0xFF475569)
                    )
                    if (eta != null) {
                        Text(
                            "Dự kiến giao: $eta",
                            fontSize = 11.sp,
                            color = Color(0xFF047857),
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        "Phí: ${WaybillUiHelper.formatVnd(order.shippingFee)} · COD: ${WaybillUiHelper.formatVnd(order.codAmount)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = FDeliOrange
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = api.getOrderLabel(order.trackingCode)
                                    if (res.isSuccessful) activeLabel = res.body()?.data
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tem A6", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { onOpenTracking(order.trackingCode) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Hành trình", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    ShippingLabelDialog(label = activeLabel, onDismiss = { activeLabel = null })
}
