package vn.ptit.spx.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import vn.ptit.spx.android.data.RetrofitFactory
import vn.ptit.spx.android.data.SessionManager
import org.osmdroid.config.Configuration
import vn.ptit.spx.android.ui.NotificationsScreen
import vn.ptit.spx.android.ui.ProfileScreen
import vn.ptit.spx.android.ui.PublicTrackingScreen
import vn.ptit.spx.android.ui.ShipperDashboardScreen
import vn.ptit.spx.android.ui.ShipperLoginScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // osmdroid (bản đồ lộ trình UC19): bắt buộc khai báo User-Agent khi tải tile OpenStreetMap
        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
        }
        val sessionManager = SessionManager(applicationContext)

        setContent {
            MaterialTheme {
                val navController = rememberNavController()
                var gatewayUrl by remember { mutableStateOf(sessionManager.getGatewayUrl()) }
                val api = remember(gatewayUrl) { RetrofitFactory.create(gatewayUrl, sessionManager) }

                val startDestination = if (!sessionManager.getToken().isNullOrBlank()) {
                    "shipper_dashboard"
                } else {
                    "public_tracking"
                }

                NavHost(navController = navController, startDestination = startDestination) {
                    composable("public_tracking") {
                        PublicTrackingScreen(
                            api = api,
                            onNavigateToShipperLogin = {
                                // Đã đăng nhập (vd: bấm Back từ bảng điều khiển) -> quay lại bảng điều khiển, không bắt đăng nhập lại
                                val target = if (sessionManager.getToken().isNullOrBlank()) "shipper_login" else "shipper_dashboard"
                                navController.navigate(target) { launchSingleTop = true }
                            }
                        )
                    }
                    composable("shipper_login") {
                        ShipperLoginScreen(
                            api = api,
                            sessionManager = sessionManager,
                            onGatewayUrlChanged = { gatewayUrl = it },
                            onLoginSuccess = {
                                navController.navigate("shipper_dashboard") {
                                    popUpTo("public_tracking")
                                }
                            },
                            onBackToTracking = { navController.popBackStack() }
                        )
                    }
                    composable("shipper_dashboard") {
                        ShipperDashboardScreen(
                            api = api,
                            sessionManager = sessionManager,
                            onLogout = {
                                navController.navigate("public_tracking") {
                                    popUpTo(0)
                                }
                            },
                            onOpenNotifications = { navController.navigate("notifications") },
                            onOpenProfile = { navController.navigate("profile") }
                        )
                    }
                    composable("profile") {
                        ProfileScreen(api = api, sessionManager = sessionManager, onBack = { navController.popBackStack() })
                    }
                    composable("notifications") {
                        NotificationsScreen(api = api, onBack = { navController.popBackStack() })
                    }
                }
            }
        }
    }
}
