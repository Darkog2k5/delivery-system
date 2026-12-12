package vn.ptit.spx.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.ptit.spx.android.data.RetrofitFactory
import vn.ptit.spx.android.data.SessionManager
import vn.ptit.spx.android.ui.*

private val FDeliOrange = Color(0xFFEE4D2D)

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sessionManager = SessionManager(applicationContext)

        setContent {
            MaterialTheme {
                var gatewayUrl by remember { mutableStateOf(sessionManager.getGatewayUrl()) }
                val api = remember(gatewayUrl) { RetrofitFactory.create(gatewayUrl, sessionManager) }

                var currentRole by remember { mutableStateOf(sessionManager.getRole()) }
                var selectedSection by remember { mutableStateOf("track") }
                var pendingTrackCode by remember { mutableStateOf<String?>(null) }

                var showGatewayDialog by remember { mutableStateOf(false) }
                var gatewayInput by remember { mutableStateOf(gatewayUrl) }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("F", color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp)
                                    Text("Deli", color = FDeliOrange, fontWeight = FontWeight.Black, fontSize = 20.sp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        currentRole?.let { "${sessionManager.getUserCode()} (${it.removePrefix("ROLE_")})" }
                                            ?: "Smart Logistics",
                                        color = Color(0xFFCBD5E1),
                                        fontSize = 12.sp
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color(0xFF0F172A),
                                titleContentColor = Color.White
                            ),
                            actions = {
                                IconButton(onClick = {
                                    gatewayInput = gatewayUrl
                                    showGatewayDialog = true
                                }) {
                                    Icon(Icons.Default.Settings, contentDescription = "Cấu hình API Gateway", tint = Color.White)
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar(containerColor = Color.White) {
                            NavigationBarItem(
                                selected = selectedSection == "track",
                                onClick = { selectedSection = "track" },
                                icon = { Icon(Icons.Default.Search, contentDescription = null) },
                                label = { Text("Tra cứu", fontSize = 10.sp) }
                            )
                            NavigationBarItem(
                                selected = selectedSection == "shop",
                                onClick = { selectedSection = "shop" },
                                icon = { Icon(Icons.Default.Store, contentDescription = null) },
                                label = { Text("Gửi hàng", fontSize = 10.sp) }
                            )
                            NavigationBarItem(
                                selected = selectedSection == "admin",
                                onClick = { selectedSection = "admin" },
                                icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                                label = { Text("Điều phối", fontSize = 10.sp) }
                            )
                            NavigationBarItem(
                                selected = selectedSection == "shipper",
                                onClick = { selectedSection = "shipper" },
                                icon = { Icon(Icons.Default.LocalShipping, contentDescription = null) },
                                label = { Text("Tài xế", fontSize = 10.sp) }
                            )
                            NavigationBarItem(
                                selected = selectedSection == "auth",
                                onClick = { selectedSection = "auth" },
                                icon = { Icon(Icons.Default.Person, contentDescription = null) },
                                label = { Text(if (currentRole == null) "Đăng nhập" else "Tài khoản", fontSize = 10.sp) }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (selectedSection) {
                            "track" -> PublicTrackingScreen(
                                api = api,
                                initialCode = pendingTrackCode
                            )

                            "shop" -> ShopPortalScreen(
                                api = api,
                                sessionManager = sessionManager,
                                onRequireLogin = { selectedSection = "auth" },
                                onOpenTracking = { code ->
                                    pendingTrackCode = code
                                    selectedSection = "track"
                                }
                            )

                            "admin" -> AdminDashboardScreen(
                                api = api,
                                sessionManager = sessionManager,
                                onRequireAdminLogin = { selectedSection = "auth" },
                                onOpenTracking = { code ->
                                    pendingTrackCode = code
                                    selectedSection = "track"
                                }
                            )

                            "shipper" -> ShipperDashboardScreen(
                                api = api,
                                sessionManager = sessionManager,
                                onRequireShipperLogin = { selectedSection = "auth" }
                            )

                            "auth" -> AuthScreen(
                                api = api,
                                sessionManager = sessionManager,
                                currentRole = currentRole,
                                onAuthChanged = { newRole ->
                                    currentRole = newRole
                                    selectedSection = when (newRole) {
                                        "ROLE_ADMIN" -> "admin"
                                        "ROLE_SHIPPER" -> "shipper"
                                        "ROLE_CUSTOMER" -> "shop"
                                        else -> "track"
                                    }
                                }
                            )
                        }
                    }
                }

                if (showGatewayDialog) {
                    AlertDialog(
                        onDismissRequest = { showGatewayDialog = false },
                        title = { Text("Cấu hình địa chỉ API Gateway (:8080)") },
                        text = {
                            Column {
                                Text(
                                    "Máy ảo Android Studio dùng http://10.0.2.2:8080/\nMáy thật cùng mạng Wi-Fi nhập http://<IP_LAN>:8080/",
                                    fontSize = 12.sp,
                                    color = Color(0xFF475569)
                                )
                                OutlinedTextField(
                                    value = gatewayInput,
                                    onValueChange = { gatewayInput = it },
                                    label = { Text("Gateway URL") },
                                    singleLine = true
                                )
                            }
                        },
                        confirmButton = {
                            Button(onClick = {
                                val normalized = WaybillUiHelper.normalizeBaseUrl(gatewayInput)
                                sessionManager.saveGatewayUrl(normalized)
                                gatewayUrl = normalized
                                showGatewayDialog = false
                            }) {
                                Text("Lưu cấu hình")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showGatewayDialog = false }) { Text("Hủy") }
                        }
                    )
                }
            }
        }
    }
}
