package vn.ptit.spx.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import vn.ptit.spx.android.data.PublicShipperLocation
import vn.ptit.spx.android.data.SpxApiService

private const val REFRESH_MS = 30_000L

/**
 * UC31 – Vị trí tài xế trên màn tra cứu: chỉ khi đơn đang đi giao, tự làm mới 30 giây.
 * Server chỉ trả vị trí khi tài xế chia sẻ GPS gần đây; ngược lại trả lý do (available=false).
 */
@Composable
fun ShipperLiveLocationCard(api: SpxApiService, trackingCode: String) {
    var location by remember(trackingCode) { mutableStateOf<PublicShipperLocation?>(null) }
    var error by remember(trackingCode) { mutableStateOf<String?>(null) }

    LaunchedEffect(trackingCode) {
        while (true) {
            try {
                val res = api.publicShipperLocation(trackingCode)
                if (res.isSuccessful) {
                    location = res.body()?.data
                    error = null
                } else {
                    error = "Không tải được vị trí tài xế (HTTP ${res.code()})"
                }
            } catch (e: Exception) {
                error = "Không tải được vị trí tài xế"
            }
            delay(REFRESH_MS)
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Navigation, contentDescription = null, tint = Color(0xFFEE4D2D), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Vị trí tài xế", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            val loc = location
            when {
                error != null -> Text(error!!, fontSize = 12.sp, color = Color(0xFFBE123C))
                loc == null -> Text("Đang tải vị trí...", fontSize = 12.sp, color = Color(0xFF64748B))
                !loc.available || loc.position == null ->
                    Text(loc.reason ?: "Chưa có vị trí tài xế", fontSize = 12.sp, color = Color(0xFF64748B))
                else -> {
                    val parts = listOfNotNull(
                        loc.shipperName?.let { "Tài xế $it" },
                        loc.distanceKm?.let { "còn ${WaybillUiHelper.formatKm(it)}" },
                        loc.etaMinutes?.let { "dự kiến ~${WaybillUiHelper.formatDuration(it)}" }
                    )
                    Text(parts.joinToString(" · "), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                    loc.updatedAt?.let {
                        Text("Cập nhật ${WaybillUiHelper.formatDateTime(it)}", fontSize = 11.sp, color = Color(0xFF64748B))
                    }
                    Spacer(Modifier.height(8.dp))
                    LiveMap(loc, Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)))
                }
            }
        }
    }
}

@Composable
private fun LiveMap(loc: PublicShipperLocation, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                controller.setZoom(14.0)
            }
        },
        // Giải phóng bộ đệm tile và luồng tải khi rời màn hình
        onRelease = { map -> map.onDetach() },
        update = { map ->
            map.overlays.clear()
            val points = mutableListOf<GeoPoint>()
            loc.position?.let { p ->
                val gp = GeoPoint(p.lat, p.lng)
                points += gp
                map.overlays.add(Marker(map).apply {
                    position = gp
                    title = "Tài xế ${loc.shipperName.orEmpty()}"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                })
            }
            loc.destination?.let { d ->
                val gp = GeoPoint(d.lat, d.lng)
                points += gp
                map.overlays.add(Marker(map).apply {
                    position = gp
                    title = "Điểm giao: ${d.district.orEmpty()}"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                })
            }
            val roadPoints = loc.routePath?.takeIf { it.size >= 2 }?.map { GeoPoint(it.lat, it.lng) }
            if (roadPoints != null) {
                map.overlays.add(Polyline(map).apply {
                    setPoints(roadPoints)
                    outlinePaint.color = android.graphics.Color.parseColor("#EE4D2D")
                    outlinePaint.strokeWidth = 7f
                })
            }
            if (points.size >= 2) {
                map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points).increaseByScale(1.4f), false) }
            } else if (points.size == 1) {
                map.controller.setCenter(points[0])
            }
            map.invalidate()
        }
    )
}
