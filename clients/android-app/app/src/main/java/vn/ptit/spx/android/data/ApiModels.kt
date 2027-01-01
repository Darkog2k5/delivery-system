package vn.ptit.spx.android.data

data class StandardApiResponse<T>(
    val status: Int,
    val message: String,
    val data: T?
)

data class LoginRequest(
    val identifier: String,
    val password: String
)

data class RegisterRequest(
    val fullName: String,
    val phone: String,
    val password: String,
    val role: String = "CUSTOMER",
    val hubCode: String? = "HUB-Q1",
    val defaultAddress: String? = "Quận 1, TP. Hồ Chí Minh"
)

data class UserDto(
    val id: Long,
    val userCode: String,
    val fullName: String,
    val phone: String,
    val role: String,
    val hubCode: String?,
    val email: String? = null,
    val defaultAddress: String? = null,
    /** UC24: PENDING | APPROVED | REJECTED (chỉ với tài xế). */
    val approvalStatus: String? = null
)

data class AuthData(
    /** null khi tài xế vừa đăng ký và đang chờ Admin duyệt (UC24). */
    val accessToken: String?,
    val tokenType: String?,
    val expiresInMs: Long,
    val user: UserDto,
    /** Bộ mã khôi phục mật khẩu – chỉ có ngay sau khi đăng ký, hiển thị một lần. */
    val recoveryCodes: List<String>? = null
)

data class DistrictLocation(
    val district: String,
    val province: String? = null,
    val region: String? = null,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val hubCode: String = "HUB-Q1",
    val hubName: String = ""
)

data class CalculateFeeRequest(
    val senderDistrict: String,
    val receiverDistrict: String,
    val actualWeightGram: Int,
    val lengthCm: Double = 10.0,
    val widthCm: Double = 10.0,
    val heightCm: Double = 10.0,
    val senderAddress: String? = null,
    val receiverAddress: String? = null
)

data class FeeCalculationResult(
    val distanceKm: Double,
    val actualWeightGram: Int,
    val volumetricWeightGram: Int,
    val chargeableWeightGram: Int,
    val baseFee: Long,
    val distanceSurcharge: Long,
    val weightSurcharge: Long,
    val shippingFee: Long,
    val originHubCode: String,
    val destinationHubCode: String,
    val routeType: String? = null,
    val routeTypeLabel: String? = null,
    val warnings: List<String>? = null
)

data class EtaPredictRequest(
    val senderDistrict: String,
    val receiverDistrict: String,
    val actualWeightGram: Int,
    val lengthCm: Double = 10.0,
    val widthCm: Double = 10.0,
    val heightCm: Double = 10.0,
    val distanceKm: Double? = null
)

data class EtaPredictionResult(
    val senderDistrict: String,
    val receiverDistrict: String,
    val distanceKm: Double,
    val routeType: String,
    val routeTypeLabel: String,
    val originHubCode: String,
    val destinationHubCode: String,
    val chargeableWeightGram: Int,
    val minHours: Double,
    val medianHours: Double,
    val maxHours: Double,
    val estimatedDeliveryFrom: String,
    val estimatedDeliveryTo: String,
    val displayRange: String,
    val shortRange: String,
    val confidenceLevel: Double,
    val algorithm: String,
    val explanationFactors: List<String> = emptyList()
)

data class EtaFeatureImportance(
    val feature: String,
    val label: String,
    val importance: Double,
    val percentage: Double
)

data class EtaDatasetSummary(
    val totalSamples: Int,
    val trainSamples: Int,
    val testSamples: Int,
    val locationsCount: Int,
    val scope: String
)

data class EtaMetricsScores(
    val maeHours: Double,
    val rmseHours: Double,
    val r2Score: Double,
    val pinballLoss10: Double,
    val pinballLoss50: Double,
    val pinballLoss90: Double,
    val intervalCoverageRate: Double,
    val dayWindowCoverageRate: Double
)

data class EtaMetricsData(
    val modelName: String,
    val algorithm: String,
    val theoreticalFoundations: List<String> = emptyList(),
    val datasetSummary: EtaDatasetSummary,
    val metrics: EtaMetricsScores,
    val featureImportance: List<EtaFeatureImportance> = emptyList()
)

data class CreateOrderRequest(
    val senderName: String?,
    val senderPhone: String?,
    val senderAddress: String,
    val senderDistrict: String,
    val receiverName: String,
    val receiverPhone: String,
    val receiverAddress: String,
    val receiverDistrict: String,
    val itemName: String,
    val actualWeightGram: Int,
    val lengthCm: Double,
    val widthCm: Double,
    val heightCm: Double,
    val codAmount: Long,
    val note: String?
)

data class OrderItem(
    val id: Long,
    val trackingCode: String,
    val customerCode: String,
    val senderName: String,
    val senderPhone: String,
    val senderAddress: String,
    val senderDistrict: String,
    val receiverName: String,
    val receiverPhone: String,
    val receiverAddress: String,
    val receiverDistrict: String,
    val itemName: String,
    val chargeableWeightGram: Int,
    val distanceKm: Double,
    val shippingFee: Long,
    val codAmount: Long,
    val note: String?,
    val hubCode: String,
    val assignedShipperCode: String?,
    val orderStatus: String,
    val deliveryAttempts: Int,
    val failReason: String?,
    val estimatedDeliveryFrom: String? = null,
    val estimatedDeliveryTo: String? = null,
    val routeType: String? = null,
    val createdAt: String? = null
)

data class OrderLabel(
    val trackingCode: String,
    val barcodeFormat: String,
    val barcodeValue: String,
    val qrTrackingUrl: String,
    val paperSizeMm: String,
    val hubCode: String,
    val senderName: String,
    val senderPhone: String,
    val senderAddress: String,
    val receiverName: String,
    val receiverPhone: String,
    val receiverAddress: String,
    val itemName: String,
    val chargeableWeightGram: Int,
    val codAmount: Long,
    val shippingFee: Long,
    val note: String?,
    val orderStatus: String,
    val estimatedDeliveryFrom: String? = null,
    val estimatedDeliveryTo: String? = null,
    val routeType: String? = null,
    val createdAt: String? = null
)

// ---------------- UC03: quên mật khẩu ----------------
data class ForgotPasswordBody(val identifier: String)
data class ForgotPasswordResult(
    val maskedPhone: String?,
    val deliveryChannel: String?,
    val expiresInSeconds: Long,
    val maxAttempts: Int,
    /** Chỉ có ở môi trường demo (chưa tích hợp nhà mạng SMS). */
    val demoOtp: String?
)
data class ResetPasswordBody(val identifier: String, val otp: String, val newPassword: String)

// ---------------- Quên mật khẩu bằng mã khôi phục (OTP ở trên giữ lại làm dự phòng) ----------------
data class RecoverPasswordBody(val identifier: String, val recoveryCode: String, val newPassword: String)
data class RecoverPasswordResult(val remainingCodes: Int)
data class RegenerateCodesBody(val currentPassword: String)
data class RecoveryCodesIssued(val codes: List<String>, val generatedAt: String?)
data class RecoveryCodesStatus(val total: Int, val remaining: Int, val generatedAt: String?)

// ---------------- UC04: hồ sơ cá nhân ----------------
data class UpdateProfileBody(val fullName: String, val email: String?, val defaultAddress: String?)
data class ChangePasswordBody(val currentPassword: String, val newPassword: String)

// ---------------- UC31: vị trí tài xế khi tra cứu ----------------
data class GeoPointDto(val lat: Double, val lng: Double)
data class DestinationDto(val lat: Double, val lng: Double, val district: String?)
data class PublicShipperLocation(
    val trackingCode: String,
    val orderStatus: String?,
    val destination: DestinationDto?,
    val available: Boolean,
    val reason: String?,
    val shipperName: String?,
    val position: GeoPointDto?,
    val updatedAt: String?,
    val distanceKm: Double?,
    val etaMinutes: Int?,
    val distanceSource: String? = null,
    val routePath: List<GeoPointDto>? = null
)

data class ShipperProfile(
    val shipperCode: String,
    val fullName: String,
    val phone: String,
    val hubCode: String,
    val vehiclePlate: String,
    val isOnline: Boolean,
    val activeOrdersCount: Int,
    val codHolding: Long
)

data class HubInfo(
    val hubCode: String,
    val hubName: String,
    val district: String,
    val address: String
)

data class DispatchSummary(
    val totalOrders: Int,
    val byStatus: Map<String, Int> = emptyMap(),
    val totalCodAmount: Long,
    val onlineShippers: Int,
    val totalShippers: Int
)

data class DispatchDashboardData(
    val summary: DispatchSummary,
    val orders: List<DispatchOrder> = emptyList(),
    val shippers: List<ShipperProfile> = emptyList(),
    val hubs: List<HubInfo> = emptyList()
)

data class AssignShipperBody(
    val trackingCode: String,
    val shipperCode: String,
    val hubCode: String? = null
)

data class DispatchOrder(
    val trackingCode: String,
    val customerCode: String,
    val senderName: String,
    val senderPhone: String,
    val senderAddress: String,
    val senderDistrict: String,
    val receiverName: String,
    val receiverPhone: String,
    val receiverAddress: String,
    val receiverDistrict: String,
    val itemName: String,
    val shippingFee: Long,
    val codAmount: Long,
    val hubCode: String,
    val assignedShipperCode: String?,
    val assignedShipperName: String?,
    val orderStatus: String,
    val deliveryAttempts: Int,
    val failReason: String?,
    val estimatedDeliveryFrom: String? = null,
    val estimatedDeliveryTo: String? = null,
    val routeType: String? = null,
    val updatedAt: String? = null,
    /** UC33: đường dẫn ảnh minh chứng (cần JWT để tải) */
    val proofImageUrl: String? = null
)

data class TrackingTimelineItem(
    val eventId: String?,
    val status: String,
    val title: String,
    val description: String?,
    val location: String?,
    val actorCode: String?,
    val hubCode: String?,
    val occurredAt: String
)

/**
 * Hành trình vận đơn. Người không có quyền (chưa đăng nhập, không phải tài xế được gán)
 * nhận bản rút gọn: detailLevel = "PUBLIC", các trường nhạy cảm để trống/0.
 */
data class TrackingReadModel(
    val trackingCode: String,
    val senderName: String?,
    val senderDistrict: String?,
    val receiverName: String?,
    val receiverDistrict: String?,
    val receiverPhone: String?,
    val itemName: String?,
    val codAmount: Long,
    val shippingFee: Long,
    val currentStatus: String,
    val hubCode: String?,
    val assignedShipperCode: String?,
    val assignedShipperName: String?,
    val deliveryAttempts: Int,
    val failReason: String?,
    val estimatedDeliveryFrom: String? = null,
    val estimatedDeliveryTo: String? = null,
    val routeType: String? = null,
    val timeline: List<TrackingTimelineItem>? = emptyList(),
    val updatedAt: String? = null,
    val detailLevel: String? = null
)

data class PublicTrackingSummary(
    val trackingCode: String,
    val currentStatus: String,
    val senderDistrict: String,
    val receiverDistrict: String,
    val itemName: String,
    val estimatedDeliveryFrom: String? = null,
    val estimatedDeliveryTo: String? = null,
    val routeType: String? = null,
    val updatedAt: String? = null
)

data class ShipperStatusBody(val isOnline: Boolean)
data class PickupConfirmBody(val scannedBarcode: String, val note: String? = null)
data class TransitUpdateBody(val targetStatus: String, val note: String? = null)
data class DeliverConfirmBody(
    val proofImageUrl: String?,
    val receiverSignature: String,
    val codCollected: Boolean? = true,
    val note: String? = null
)
data class FailDeliveryBody(val reason: String)

// ---------------- UC15: thông báo ----------------
data class NotificationItem(
    val notificationId: String,
    val targetUserCode: String?,
    val trackingCode: String?,
    val title: String,
    val message: String,
    val category: String?,
    val isRead: Boolean,
    val readAt: String?,
    val createdAt: String
)

data class UnreadCount(val unread: Int)
data class ReadAllResult(val updated: Int)

// ---------------- UC22: nộp COD ----------------
data class CodPendingOrder(
    val trackingCode: String,
    val receiverName: String?,
    val codAmount: Long,
    val deliveredAt: String?
)

data class CodRemittance(
    val remittanceCode: String,
    val shipperCode: String,
    val shipperName: String?,
    val hubCode: String?,
    val amount: Long,
    val orderCount: Int,
    val trackingCodes: List<String>?,
    val status: String,
    val note: String?,
    val submittedAt: String,
    val reviewedBy: String?,
    val reviewedAt: String?,
    val reviewNote: String?
)

data class ShipperCodOverview(
    val shipperCode: String,
    val codHolding: Long,
    val pendingAmount: Long,
    val pendingOrders: List<CodPendingOrder>,
    val activeRemittance: CodRemittance?,
    val history: List<CodRemittance>
)

data class RemitCodBody(val note: String?)

// ---------------- UC23: thu nhập ----------------
data class ShipperDayStat(
    val date: String,
    val pickups: Int,
    val delivered: Int,
    val failed: Int,
    val codCollected: Long,
    val earnings: Long,
    val successRate: Double
)

data class ShipperStatsTotals(
    val pickups: Int,
    val delivered: Int,
    val failed: Int,
    val codCollected: Long,
    val earnings: Long,
    val successRate: Double,
    val averageEarningPerDay: Double
)

data class ShipperStats(
    val shipperCode: String,
    val days: Int,
    val from: String,
    val to: String,
    val today: ShipperDayStat,
    val totals: ShipperStatsTotals,
    val daily: List<ShipperDayStat>
)

// ---------------- UC14: đánh giá tài xế ----------------
/** Với ratings/me, trackingCode và customerCode luôn null (ẩn danh Shop). */
data class ShipperRatingEntry(
    val trackingCode: String?,
    val customerCode: String?,
    val stars: Int,
    val comment: String?,
    val ratedAt: String?
)

data class ShipperRatingSummary(
    val shipperCode: String,
    val ratingCount: Int,
    val averageStars: Double,
    /** Khóa JSON là số sao dạng chuỗi "5".."1". */
    val distribution: Map<String, Long>,
    val recent: List<ShipperRatingEntry>
)

// ---------------- UC19 / UC31: lộ trình & vị trí ----------------
data class RouteOrigin(
    val lat: Double,
    val lng: Double,
    val source: String,
    val label: String?
)

data class RouteStop(
    val lat: Double,
    val lng: Double,
    val sequence: Int,
    val trackingCode: String,
    val contactName: String?,
    val contactPhone: String?,
    val address: String?,
    val district: String?,
    val codAmount: Long,
    val legDistanceKm: Double,
    val cumulativeDistanceKm: Double,
    val etaMinutes: Int,
    val navigationUrl: String?,
    /** EXACT = tọa độ thật từ Geocoding Service; APPROXIMATE = vị trí gần đúng trong quận. */
    val locationAccuracy: String? = null
)

data class OptimizedRoute(
    val type: String,
    val shipperCode: String,
    val origin: RouteOrigin,
    val stops: List<RouteStop>,
    val totalStops: Int,
    val totalDistanceKm: Double,
    val naiveDistanceKm: Double,
    val savedPercent: Double,
    val estimatedDurationMinutes: Int,
    val totalCodAmount: Long,
    val googleMapsUrl: String?,
    val algorithm: String?,
    val distanceSource: String? = null,
    val routePath: List<GeoPointDto>? = null
)

data class LocationBody(val lat: Double, val lng: Double, val accuracy: Double?)
data class LocationAck(val lat: Double, val lng: Double, val updatedAt: String?)

// ---------------- UC33: ảnh minh chứng ----------------
data class ProofUploadResult(
    val trackingCode: String,
    val proofImageUrl: String,
    val sizeBytes: Long
)

// ---------------- UC26+: Điều phối tự động ----------------
data class AutoAssignSettings(
    val enabled: Boolean,
    val maxActiveOrders: Int,
    val updatedBy: String? = null,
    val updatedAt: String? = null,
    val assignedNow: Int? = null
)

data class UpdateAutoAssignSettingsBody(
    val enabled: Boolean? = null,
    val maxActiveOrders: Int? = null
)

data class AutoAssignRequestBody(
    val hubCode: String? = null,
    val trackingCodes: List<String>? = null
)

data class PlannedAssignmentItem(
    val trackingCode: String,
    val hubCode: String,
    val shipperCode: String?,
    val shipperName: String?,
    val loadBefore: Int?,
    val distanceKm: Double?,
    val distanceFrom: String?,
    val reason: String,
    val assigned: Boolean? = null,
    val error: String? = null
)

data class AutoAssignResult(
    val totalOrders: Int,
    val assignable: Int,
    val unassignable: Int,
    val maxActiveOrders: Int,
    val assigned: Int? = null,
    val items: List<PlannedAssignmentItem> = emptyList()
)
