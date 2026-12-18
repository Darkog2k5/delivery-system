package vn.ptit.spx.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.*
import vn.ptit.spx.android.location.LocationSharer

private val FDeliOrange = Color(0xFFEE4D2D)
private val Green = Color(0xFF047857)
private val Red = Color(0xFFBE123C)

private data class ShipperTab(val key: String, val title: String)

private val TABS = listOf(
    ShipperTab("pickup", "Cần lấy"),
    ShipperTab("delivery", "Đang giao"),
    ShipperTab("history", "Lịch sử"),
    ShipperTab("route", "Lộ trình"),
    ShipperTab("cod", "Nộp COD"),
    ShipperTab("stats", "Thu nhập"),
    ShipperTab("ratings", "Đánh giá"),
)
private val ORDER_TABS = setOf("pickup", "delivery", "history")

@Composable
fun ShipperDashboardScreen(
    api: SpxApiService,
    sessionManager: SessionManager,
    onRequireShipperLogin: () -> Unit,
    onLogout: () -> Unit = onRequireShipperLogin,
    onOpenNotifications: () -> Unit = {},
    onOpenProfile: () -> Unit = {}
) {
    val role = sessionManager.getRole()
    if (sessionManager.getToken().isNullOrBlank() || (role != "ROLE_SHIPPER" && role != "ROLE_ADMIN")) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFF8FAFC))
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Phân Hệ Tài Xế Shipper FDeli", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Vui lòng đăng nhập tài khoản Tài xế (VD: SHIPPER_01 / 123456) để bật Online, quét Barcode nhận hàng, tối ưu lộ trình và xác nhận giao hàng.",
                fontSize = 13.sp,
                color = Color(0xFF64748B)
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRequireShipperLogin,
                colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange)
            ) {
                Text("Đăng nhập tài khoản Shipper")
            }
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val effectiveShipperCode = if (role == "ROLE_ADMIN") "SHIPPER_01" else null

    var profile by remember { mutableStateOf<ShipperProfile?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var unread by remember { mutableIntStateOf(0) }

    var orders by remember { mutableStateOf<List<DispatchOrder>>(emptyList()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }

    var pickupDialogOrder by remember { mutableStateOf<DispatchOrder?>(null) }
    var scannedBarcode by remember { mutableStateOf("") }
    var deliverDialogOrder by remember { mutableStateOf<DispatchOrder?>(null) }
    var failDialogOrder by remember { mutableStateOf<DispatchOrder?>(null) }
    var failReason by remember { mutableStateOf("Không liên lạc được với người nhận") }

    // UC31: chia sẻ vị trí GPS
    var gpsStatus by remember { mutableStateOf("Chưa chia sẻ vị trí GPS") }
    var gpsOk by remember { mutableStateOf(true) }
    var sharing by remember { mutableStateOf(false) }
    val sharer = remember {
        LocationSharer(context, api, scope, onUpdate = { msg, ok -> gpsStatus = msg; gpsOk = ok })
    }
    DisposableEffect(Unit) { onDispose { sharer.stop() } }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) {
            sharing = sharer.start()
        } else {
            gpsStatus = "Bạn chưa cấp quyền vị trí cho ứng dụng"
            gpsOk = false
        }
    }

    fun toggleSharing() {
        if (sharing) {
            sharer.stop(); sharing = false; return
        }
        if (profile?.isOnline == false) {
            gpsStatus = "Hãy bật ONLINE trước khi chia sẻ vị trí"; gpsOk = false; return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) sharing = sharer.start()
        else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    val currentKey = TABS[selectedTab].key

    fun refreshAll() {
        refreshKey++
        scope.launch {
            errorBanner = null
            try {
                val pRes = api.getShipperProfile(effectiveShipperCode)
                if (pRes.code() == 401) {
                    Toast.makeText(context, "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại", Toast.LENGTH_LONG).show()
                    sharer.stop()
                    sessionManager.clearSession()
                    onLogout()
                    return@launch
                }
                if (pRes.isSuccessful) profile = pRes.body()?.data
                if (currentKey in ORDER_TABS) {
                    val oRes = api.getShipperOrders(currentKey, effectiveShipperCode)
                    if (oRes.isSuccessful) orders = oRes.body()?.data ?: emptyList()
                    else errorBanner = oRes.errorMessage("Không tải được danh sách đơn")
                }
            } catch (e: Exception) {
                errorBanner = "Lỗi đồng bộ: ${e.localizedMessage}"
            }
        }
    }

    suspend fun runAction(successMsg: String, call: suspend () -> retrofit2.Response<*>) {
        try {
            val res = call()
            if (res.isSuccessful) {
                statusBanner = successMsg
                errorBanner = null
                refreshAll()
            } else {
                errorBanner = res.errorMessage()
            }
        } catch (e: Exception) {
            errorBanner = "Lỗi mạng: ${e.localizedMessage}"
        }
    }

    LaunchedEffect(selectedTab) { refreshAll() }

    LaunchedEffect(Unit) {
        while (true) {
            try {
                val res = api.unreadCount()
                if (res.isSuccessful) unread = res.body()?.data?.unread ?: 0
            } catch (_: Exception) {
            }
            delay(30_000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF8FAFC))
    ) {
        // Shipper Status, COD & GPS Strip
        Surface(color = Color(0xFF1E293B), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onOpenProfile() }
                    ) {
                        Text(
                            "${sessionManager.getFullName() ?: profile?.fullName ?: "Tài xế"} (${profile?.shipperCode ?: "SHIPPER"})",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            "Hub: ${profile?.hubCode ?: "HUB-Q1"} · COD giữ: ${WaybillUiHelper.formatVnd(profile?.codHolding ?: 0L)}",
                            color = Color(0xFFFDBA74),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = profile?.isOnline ?: false,
                            onCheckedChange = { checked ->
                                scope.launch {
                                    try {
                                        val res = api.updateShipperStatus(ShipperStatusBody(checked))
                                        if (res.isSuccessful) {
                                            profile = res.body()?.data
                                            statusBanner = if (checked) "Đã bật trạng thái ONLINE" else "Đã chuyển OFFLINE"
                                            if (!checked && sharing) { sharer.stop(); sharing = false }
                                        } else {
                                            errorBanner = res.errorMessage()
                                        }
                                    } catch (e: Exception) {
                                        errorBanner = "Lỗi mạng: ${e.localizedMessage}"
                                    }
                                }
                            }
                        )
                        IconButton(onClick = onOpenNotifications) {
                            BadgedBox(badge = {
                                WaybillUiHelper.badgeText(unread)?.let { Badge { Text(it) } }
                            }) {
                                Icon(Icons.Default.Notifications, contentDescription = "Thông báo", tint = Color.White)
                            }
                        }
                        IconButton(onClick = { refreshAll() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Làm mới", tint = Color.White)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.MyLocation,
                        contentDescription = null,
                        tint = if (sharing) Color(0xFF34D399) else Color(0xFF94A3B8),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        gpsStatus,
                        color = if (gpsOk) Color(0xFFCBD5E1) else Color(0xFFFDA4AF),
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 2
                    )
                    TextButton(onClick = { toggleSharing() }) {
                        Text(
                            if (sharing) "Dừng GPS" else "Chia sẻ GPS",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 8.dp) {
            TABS.forEachIndexed { index, tab ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(tab.title, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                )
            }
        }

        Column(modifier = Modifier.padding(12.dp)) {
            statusBanner?.let {
                Text(it, color = Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
            }
            errorBanner?.let {
                Text(it, color = Red, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
            }

            when (currentKey) {
                "route" -> RouteTab(api, refreshKey)
                "cod" -> CodTab(api, refreshKey) { msg -> statusBanner = msg; refreshAll() }
                "stats" -> StatsTab(api, refreshKey)
                "ratings" -> RatingsTab(api, refreshKey)
                else -> OrderList(
                    api = api,
                    orders = orders,
                    isHistory = currentKey == "history",
                    onPickup = { pickupDialogOrder = it; scannedBarcode = it.trackingCode },
                    onTransit = { order, target ->
                        scope.launch {
                            runAction("${order.trackingCode}: ${WaybillUiHelper.statusLabel(target)}") {
                                api.advanceTransit(order.trackingCode, TransitUpdateBody(target))
                            }
                        }
                    },
                    onDeliver = { deliverDialogOrder = it },
                    onFail = { failDialogOrder = it }
                )
            }
        }
    }

    // Quét mã vạch để xác nhận lấy hàng (ML Kit) + ô nhập tay dự phòng cho máy ảo
    pickupDialogOrder?.let { target ->
        AlertDialog(
            onDismissRequest = { pickupDialogOrder = null },
            title = { Text("Xác nhận Lấy hàng") },
            text = {
                Column {
                    Text("Vận đơn: ${target.trackingCode}", fontWeight = FontWeight.Bold)
                    Text("${target.senderName} · ${target.senderAddress}", fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = scannedBarcode,
                        onValueChange = { scannedBarcode = it },
                        label = { Text("Mã vạch kiện hàng") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        try {
                            GmsBarcodeScanning.getClient(context).startScan()
                                .addOnSuccessListener { barcode -> barcode.rawValue?.let { scannedBarcode = it } }
                        } catch (_: Exception) {
                            // Máy ảo không có Play Services: dùng ô nhập tay
                        }
                    }) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Mở camera quét mã")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        runAction("Đã lấy hàng ${target.trackingCode}") {
                            api.confirmPickup(target.trackingCode, PickupConfirmBody(scannedBarcode.trim()))
                        }
                        pickupDialogOrder = null
                    }
                }) { Text("Xác nhận đã lấy") }
            },
            dismissButton = { TextButton(onClick = { pickupDialogOrder = null }) { Text("Đóng") } }
        )
    }

    // Giao thành công kèm ảnh minh chứng
    deliverDialogOrder?.let { target ->
        DeliverWithProofDialog(
            order = target,
            api = api,
            onDismiss = { deliverDialogOrder = null },
            onDelivered = { msg ->
                deliverDialogOrder = null
                statusBanner = msg
                errorBanner = null
                refreshAll()
            }
        )
    }

    // Báo giao thất bại
    failDialogOrder?.let { target ->
        AlertDialog(
            onDismissRequest = { failDialogOrder = null },
            title = { Text("Báo cáo Giao thất bại") },
            text = {
                Column {
                    Text("Lần giao thứ ${target.deliveryAttempts + 1}/3 · ${target.trackingCode}", fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = failReason,
                        onValueChange = { failReason = it },
                        label = { Text("Lý do thất bại (bắt buộc)") },
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = failReason.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Red),
                    onClick = {
                        scope.launch {
                            runAction("Đã ghi nhận giao thất bại ${target.trackingCode}") {
                                api.reportFailure(target.trackingCode, FailDeliveryBody(failReason.trim()))
                            }
                            failDialogOrder = null
                        }
                    }
                ) { Text("Xác nhận thất bại") }
            },
            dismissButton = { TextButton(onClick = { failDialogOrder = null }) { Text("Đóng") } }
        )
    }
}

@Composable
private fun OrderList(
    api: SpxApiService,
    orders: List<DispatchOrder>,
    isHistory: Boolean,
    onPickup: (DispatchOrder) -> Unit,
    onTransit: (DispatchOrder, String) -> Unit,
    onDeliver: (DispatchOrder) -> Unit,
    onFail: (DispatchOrder) -> Unit
) {
    if (orders.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Không có vận đơn nào trong danh mục này.", fontSize = 12.sp, color = Color(0xFF64748B))
        }
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(orders, key = { it.trackingCode }) { order ->
            val eta = WaybillUiHelper.formatEtaRange(order.estimatedDeliveryFrom, order.estimatedDeliveryTo)
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            order.trackingCode,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp
                        )
                        Text(
                            WaybillUiHelper.statusLabel(order.orderStatus),
                            color = if (order.orderStatus == "FAILED" || order.orderStatus == "CANCELLED") Red else FDeliOrange,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Lấy: ${order.senderName} – ${order.senderAddress}, ${order.senderDistrict}", fontSize = 12.sp)
                    Text(
                        "Giao: ${order.receiverName} (${order.receiverPhone}) – ${order.receiverAddress}, ${order.receiverDistrict}",
                        fontSize = 12.sp,
                        color = Color(0xFF334155)
                    )
                    if (eta != null) {
                        Text(
                            "Dự kiến giao: $eta",
                            fontSize = 11.sp,
                            color = Green,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        "Kiện hàng: ${order.itemName} · COD: ${WaybillUiHelper.formatVnd(order.codAmount)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = FDeliOrange
                    )
                    order.failReason?.takeIf { it.isNotBlank() }?.let {
                        Text("Lý do thất bại: $it", fontSize = 12.sp, color = Red)
                    }
                    if (isHistory && !order.proofImageUrl.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Ảnh minh chứng giao hàng:", fontSize = 11.sp, color = Color(0xFF64748B))
                        ProofThumbnail(api, order.proofImageUrl, Modifier.fillMaxWidth().height(150.dp))
                    }
                    Spacer(Modifier.height(10.dp))

                    when (order.orderStatus) {
                        "WAITING_FOR_PICKUP" -> Button(
                            onClick = { onPickup(order) },
                            colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Quét Barcode & Xác nhận Lấy hàng")
                        }

                        "PICKED_UP" -> Button(onClick = { onTransit(order, "IN_TRANSIT") }, modifier = Modifier.fillMaxWidth()) {
                            Text("Nhập trạm trung chuyển (IN_TRANSIT)")
                        }

                        "IN_TRANSIT" -> Button(
                            onClick = { onTransit(order, "OUT_FOR_DELIVERY") },
                            colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Bắt đầu đi giao (OUT_FOR_DELIVERY)") }

                        "OUT_FOR_DELIVERY" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onDeliver(order) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                                modifier = Modifier.weight(1f)
                            ) { Text("Giao thành công") }
                            OutlinedButton(onClick = { onFail(order) }, modifier = Modifier.weight(1f)) {
                                Text("Thất bại", color = Red)
                            }
                        }
                    }
                }
            }
        }
    }
}
