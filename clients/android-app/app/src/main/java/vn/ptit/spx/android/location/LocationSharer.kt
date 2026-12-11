package vn.ptit.spx.android.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import vn.ptit.spx.android.data.LocationBody
import vn.ptit.spx.android.data.SpxApiService
import vn.ptit.spx.android.data.errorMessage

/**
 * UC31 – Gửi vị trí GPS của tài xế lên Dispatch khi đang bật chia sẻ (app ở foreground).
 * Dùng LocationManager của hệ điều hành (GPS + mạng) để không phụ thuộc Google Play Services.
 * Gửi tối đa mỗi [minIntervalMs] hoặc khi di chuyển quá [minDistanceM] mét.
 */
class LocationSharer(
    context: Context,
    private val api: SpxApiService,
    private val scope: CoroutineScope,
    private val onUpdate: (status: String, ok: Boolean) -> Unit,
    private val minIntervalMs: Long = 15_000L,
    private val minDistanceM: Float = 20f
) {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var lastSentAt = 0L
    var isRunning = false
        private set

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = push(location)

        @Deprecated("Bắt buộc override trên API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) {
            onUpdate("Đã tắt định vị ($provider) – bật lại GPS trong Cài đặt", false)
        }
    }

    /** Gọi sau khi đã được cấp quyền ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION. */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (isRunning) return true
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) {
            onUpdate("Thiết bị đang tắt định vị – hãy bật GPS", false)
            return false
        }
        providers.forEach {
            manager.requestLocationUpdates(it, minIntervalMs, minDistanceM, listener, Looper.getMainLooper())
        }
        isRunning = true
        onUpdate("Đang chờ tín hiệu GPS…", true)
        // Gửi ngay vị trí gần nhất nếu có để khách thấy liền
        providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
            ?.let { push(it, force = true) }
        return true
    }

    fun stop() {
        if (!isRunning) return
        manager.removeUpdates(listener)
        isRunning = false
        onUpdate("Đã dừng chia sẻ vị trí", true)
    }

    private fun push(location: Location, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSentAt < minIntervalMs / 2) return
        lastSentAt = now
        scope.launch {
            try {
                val res = api.sendLocation(
                    LocationBody(location.latitude, location.longitude, location.accuracy.toDouble())
                )
                if (res.isSuccessful) {
                    onUpdate(
                        "Đã gửi vị trí %.5f, %.5f (±%dm)".format(
                            location.latitude, location.longitude, location.accuracy.toInt()
                        ),
                        true
                    )
                } else {
                    onUpdate(res.errorMessage("Không gửi được vị trí"), false)
                }
            } catch (e: Exception) {
                onUpdate("Lỗi mạng khi gửi vị trí: ${e.localizedMessage}", false)
            }
        }
    }
}
