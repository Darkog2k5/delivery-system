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
    val defaultAddress: String? = null
)

data class AuthData(
    val accessToken: String,
    val tokenType: String,
    val expiresInMs: Long,
    val user: UserDto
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
    val heightCm: Double = 10.0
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
    val routeTypeLabel: String? = null
)

data class EtaPredictRequest(
    val senderDistrict: String,
    val receiverDistrict: String,
    val actualWeightGram: Int,
    val lengthCm: Double = 10.0,
    val widthCm: Double = 10.0,
    val heightCm: Double = 10.0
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
    val updatedAt: String? = null
)

data class TrackingTimelineItem(
    val eventId: String,
    val status: String,
    val title: String,
    val description: String,
    val location: String,
    val actorCode: String,
    val hubCode: String?,
    val occurredAt: String
)

data class TrackingReadModel(
    val trackingCode: String,
    val senderName: String,
    val senderDistrict: String,
    val receiverName: String,
    val receiverDistrict: String,
    val itemName: String,
    val codAmount: Long,
    val shippingFee: Long,
    val currentStatus: String,
    val hubCode: String,
    val assignedShipperCode: String?,
    val assignedShipperName: String?,
    val deliveryAttempts: Int,
    val failReason: String?,
    val estimatedDeliveryFrom: String? = null,
    val estimatedDeliveryTo: String? = null,
    val routeType: String? = null,
    val timeline: List<TrackingTimelineItem> = emptyList(),
    val updatedAt: String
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
    val proofImageUrl: String,
    val receiverSignature: String,
    val codCollected: Boolean = true,
    val note: String? = null
)
data class FailDeliveryBody(val reason: String)
