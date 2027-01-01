package vn.ptit.spx.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import vn.ptit.spx.android.data.OptimizedRoute
import vn.ptit.spx.android.data.SpxApiService
import vn.ptit.spx.android.data.errorMessage

private val SpxOrange = Color(0xFFEE4D2D)

private fun openUrl(context: Context, url: String?) {
    if (url.isNullOrBlank()) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure {
            android.widget.Toast.makeText(
                context, "Không tìm thấy ứng dụng bản đồ hoặc trình duyệt để mở chỉ đường", android.widget.Toast.LENGTH_LONG
            ).show()
        }
}

/** UC19 – Lộ trình lấy/giao tối ưu trên bản đồ OpenStreetMap (không cần Google Maps API key). */
@Composable
fun RouteTab(api: SpxApiService, refreshKey: Int) {
    val context = LocalContext.current
    var type by remember { mutableStateOf("delivery") }
    var route by remember { mutableStateOf<OptimizedRoute?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(type, refreshKey) {
        loading = true
        error = null
        try {
            val res = api.shipperRoute(type)
            if (res.isSuccessful) route = res.body()?.data else {
                route = null
                error = res.errorMessage("Không tải được lộ trình")
            }
        } catch (e: Exception) {
            route = null
            error = "Lỗi mạng: ${e.localizedMessage}"
        } finally {
            loading = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(selected = type == "delivery", onClick = { type = "delivery" }, label = { Text("Tuyến giao hàng") })
            FilterChip(selected = type == "pickup", onClick = { type = "pickup" }, label = { Text("Tuyến lấy hàng") })
            if (loading) CircularProgressIndicator(Modifier.size(20.dp).align(Alignment.CenterVertically), strokeWidth = 2.dp)
        }
        error?.let { Text(it, color = Color(0xFFBE123C), fontSize = 12.sp) }
        val r = route ?: return@Column
        if (r.stops.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                if (type == "delivery") "Không có đơn đang đi giao." else "Không có đơn chờ lấy hàng.",
                color = Color(0xFF64748B),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            item {
                RouteMap(r, Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(14.dp)))
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MiniStat("Quãng đường", WaybillUiHelper.formatKm(r.totalDistanceKm), Modifier.weight(1f))
                    MiniStat("Dự kiến", WaybillUiHelper.formatDuration(r.estimatedDurationMinutes), Modifier.weight(1f))
                    MiniStat("Tiết kiệm", WaybillUiHelper.formatPercent(r.savedPercent), Modifier.weight(1f))
                }
            }
            item {
                Text(
                    "Xuất phát: ${r.origin.label ?: r.origin.source} · ${r.algorithm ?: ""}",
                    fontSize = 11.sp,
                    color = Color(0xFF64748B)
                )
            }
            item {
                Button(
                    onClick = { openUrl(context, r.googleMapsUrl) },
                    colors = ButtonDefaults.buttonColors(containerColor = SpxOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Navigation, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Mở toàn tuyến trên Google Maps")
                }
            }
            items(r.stops) { stop ->
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = SpxOrange, shape = CircleShape, modifier = Modifier.size(28.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("${stop.sequence}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stop.trackingCode, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${stop.contactName ?: ""} · ${stop.contactPhone ?: ""}", fontSize = 12.sp)
                            Text("${stop.address ?: ""}, ${stop.district ?: ""}", fontSize = 12.sp, color = Color(0xFF475569))
                            if (stop.locationAccuracy == "APPROXIMATE") {
                                Text(
                                    "Vị trí trên bản đồ là gần đúng (Chỉ đường vẫn tìm theo địa chỉ)",
                                    fontSize = 10.sp,
                                    color = Color(0xFFB45309),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                "+${WaybillUiHelper.formatKm(stop.legDistanceKm)} · ~${stop.etaMinutes} phút" +
                                    if (stop.codAmount > 0) " · COD ${WaybillUiHelper.formatVnd(stop.codAmount)}" else "",
                                fontSize = 11.sp,
                                color = SpxOrange,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        IconButton(onClick = { openUrl(context, stop.navigationUrl) }) {
                            Icon(Icons.AutoMirrored.Filled.DirectionsRun, contentDescription = "Chỉ đường", tint = SpxOrange)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MiniStat(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color(0xFF0F172A)) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(10.dp)) {
            Text(label, fontSize = 11.sp, color = Color(0xFF64748B))
            Text(value, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = valueColor)
        }
    }
}

@Composable
private fun RouteMap(route: OptimizedRoute, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                controller.setZoom(13.0)
            }
        },
        // Giải phóng bộ đệm tile và luồng tải khi rời màn hình
        onRelease = { map -> map.onDetach() },
        update = { map ->
            map.overlays.clear()
            val origin = GeoPoint(route.origin.lat, route.origin.lng)
            val markerPoints = listOf(origin) + route.stops.map { GeoPoint(it.lat, it.lng) }
            val roadPolyline = route.routePath?.takeIf { it.size >= 2 }?.map { GeoPoint(it.lat, it.lng) } ?: markerPoints
            map.overlays.add(Polyline(map).apply {
                setPoints(roadPolyline)
                outlinePaint.color = android.graphics.Color.parseColor("#EE4D2D")
                outlinePaint.strokeWidth = 8f
            })
            map.overlays.add(Marker(map).apply {
                position = origin
                title = "Xuất phát: ${route.origin.label ?: route.origin.source}"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            })
            route.stops.forEach { stop ->
                map.overlays.add(Marker(map).apply {
                    position = GeoPoint(stop.lat, stop.lng)
                    title = "${stop.sequence}. ${stop.trackingCode}"
                    snippet = "${stop.contactName ?: ""} – ${stop.address ?: ""}"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                })
            }
            if (markerPoints.size >= 2) {
                val box = BoundingBox.fromGeoPoints(markerPoints)
                map.post { map.zoomToBoundingBox(box.increaseByScale(1.3f), false) }
            } else {
                map.controller.setCenter(origin)
            }
            map.invalidate()
        }
    )
}
