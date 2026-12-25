package vn.ptit.spx.android.data

import com.google.gson.JsonParser
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*
import vn.ptit.spx.android.ui.WaybillUiHelper
import java.util.concurrent.TimeUnit

interface SpxApiService {

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): Response<StandardApiResponse<AuthData>>

    @POST("api/auth/register")
    suspend fun register(@Body body: RegisterRequest): Response<StandardApiResponse<AuthData>>

    @GET("api/orders/locations")
    suspend fun getLocations(): Response<StandardApiResponse<List<DistrictLocation>>>

    @POST("api/orders/calculate-fee")
    suspend fun calculateFee(@Body body: CalculateFeeRequest): Response<StandardApiResponse<FeeCalculationResult>>

    @POST("api/eta/predict")
    suspend fun predictEta(@Body body: EtaPredictRequest): Response<StandardApiResponse<EtaPredictionResult>>

    @GET("api/eta/metrics")
    suspend fun getEtaMetrics(): Response<StandardApiResponse<EtaMetricsData>>

    @POST("api/orders")
    suspend fun createOrder(@Body body: CreateOrderRequest): Response<StandardApiResponse<OrderItem>>

    @GET("api/orders/my")
    suspend fun getMyOrders(): Response<StandardApiResponse<List<OrderItem>>>

    @GET("api/orders/{trackingCode}/label")
    suspend fun getOrderLabel(
        @Path("trackingCode") trackingCode: String
    ): Response<StandardApiResponse<OrderLabel>>

    // ---------------- UC03: quên mật khẩu (công khai) ----------------
    @POST("api/auth/forgot-password")
    suspend fun forgotPassword(@Body body: ForgotPasswordBody): Response<StandardApiResponse<ForgotPasswordResult>>

    @POST("api/auth/reset-password")
    suspend fun resetPassword(@Body body: ResetPasswordBody): Response<StandardApiResponse<Map<String, Any>>>

    // ---------------- Quên mật khẩu bằng mã khôi phục ----------------
    @POST("api/auth/recover")
    suspend fun recoverPassword(@Body body: RecoverPasswordBody): Response<StandardApiResponse<RecoverPasswordResult>>

    @GET("api/users/me/recovery-codes")
    suspend fun recoveryCodesStatus(): Response<StandardApiResponse<RecoveryCodesStatus>>

    @POST("api/users/me/recovery-codes")
    suspend fun regenerateRecoveryCodes(@Body body: RegenerateCodesBody): Response<StandardApiResponse<RecoveryCodesIssued>>

    // ---------------- UC04: hồ sơ cá nhân ----------------
    @GET("api/auth/me")
    suspend fun me(): Response<StandardApiResponse<UserDto>>

    /** Trả JWT mới vì họ tên nằm trong token. */
    @PUT("api/users/me")
    suspend fun updateProfile(@Body body: UpdateProfileBody): Response<StandardApiResponse<AuthData>>

    @PUT("api/users/me/password")
    suspend fun changePassword(@Body body: ChangePasswordBody): Response<StandardApiResponse<Map<String, Any>>>

    // ---------------- UC31: vị trí tài xế trên màn tra cứu (công khai) ----------------
    @GET("api/dispatch/public/orders/{trackingCode}/shipper-location")
    suspend fun publicShipperLocation(
        @Path("trackingCode") trackingCode: String
    ): Response<StandardApiResponse<PublicShipperLocation>>

    @GET("api/tracking/{trackingCode}")
    suspend fun trackOrderPublic(
        @Path("trackingCode") trackingCode: String,
        /** 4 số cuối SĐT người nhận (null = không gửi header) → bản PUBLIC_VERIFIED có tên viết tắt. */
        @Header("X-Receiver-Phone-Last4") receiverPhoneLast4: String? = null
    ): Response<StandardApiResponse<TrackingReadModel>>

    @GET("api/tracking/recent/public")
    suspend fun getRecentPublicTracking(): Response<StandardApiResponse<List<PublicTrackingSummary>>>

    @GET("api/dispatch/dashboard")
    suspend fun getDispatchDashboard(
        @Query("status") status: String? = null,
        @Query("hubCode") hubCode: String? = null,
        @Query("search") search: String? = null
    ): Response<StandardApiResponse<DispatchDashboardData>>

    @POST("api/dispatch/assign")
    suspend fun assignShipper(
        @Body body: AssignShipperBody
    ): Response<StandardApiResponse<DispatchOrder>>

    @GET("api/dispatch/assign/auto/settings")
    suspend fun getAutoAssignSettings(): Response<StandardApiResponse<AutoAssignSettings>>

    @PATCH("api/dispatch/assign/auto/settings")
    suspend fun updateAutoAssignSettings(
        @Body body: UpdateAutoAssignSettingsBody
    ): Response<StandardApiResponse<AutoAssignSettings>>

    @POST("api/dispatch/assign/auto/preview")
    suspend fun previewAutoAssign(
        @Body body: AutoAssignRequestBody = AutoAssignRequestBody()
    ): Response<StandardApiResponse<AutoAssignResult>>

    @POST("api/dispatch/assign/auto")
    suspend fun runAutoAssign(
        @Body body: AutoAssignRequestBody = AutoAssignRequestBody()
    ): Response<StandardApiResponse<AutoAssignResult>>

    @GET("api/dispatch/shipper/profile")
    suspend fun getShipperProfile(
        @Query("shipperCode") shipperCode: String? = null
    ): Response<StandardApiResponse<ShipperProfile>>

    @PATCH("api/dispatch/shipper/status")
    suspend fun updateShipperStatus(
        @Body body: ShipperStatusBody
    ): Response<StandardApiResponse<ShipperProfile>>

    @GET("api/dispatch/shipper/orders")
    suspend fun getShipperOrders(
        @Query("tab") tab: String? = null,
        @Query("shipperCode") shipperCode: String? = null
    ): Response<StandardApiResponse<List<DispatchOrder>>>

    @POST("api/dispatch/orders/{trackingCode}/pickup")
    suspend fun confirmPickup(
        @Path("trackingCode") trackingCode: String,
        @Body body: PickupConfirmBody
    ): Response<StandardApiResponse<DispatchOrder>>

    @POST("api/dispatch/orders/{trackingCode}/transit")
    suspend fun advanceTransit(
        @Path("trackingCode") trackingCode: String,
        @Body body: TransitUpdateBody
    ): Response<StandardApiResponse<DispatchOrder>>

    @POST("api/dispatch/orders/{trackingCode}/deliver")
    suspend fun confirmDelivery(
        @Path("trackingCode") trackingCode: String,
        @Body body: DeliverConfirmBody
    ): Response<StandardApiResponse<DispatchOrder>>

    @POST("api/dispatch/orders/{trackingCode}/fail")
    suspend fun reportFailure(
        @Path("trackingCode") trackingCode: String,
        @Body body: FailDeliveryBody
    ): Response<StandardApiResponse<DispatchOrder>>

    // ---------- UC33: ảnh minh chứng giao hàng ----------
    @Multipart
    @POST("api/dispatch/orders/{trackingCode}/proof")
    suspend fun uploadProof(
        @Path("trackingCode") trackingCode: String,
        @Part photo: MultipartBody.Part
    ): Response<StandardApiResponse<ProofUploadResult>>

    /** Tải ảnh minh chứng (đường dẫn tương đối dạng /api/dispatch/proofs/...; cần JWT). */
    @Streaming
    @GET
    suspend fun downloadProof(@Url url: String): Response<ResponseBody>

    // ---------- UC15: thông báo ----------
    @GET("api/notifications/my")
    suspend fun myNotifications(): Response<StandardApiResponse<List<NotificationItem>>>

    @GET("api/notifications/my/unread-count")
    suspend fun unreadCount(): Response<StandardApiResponse<UnreadCount>>

    @PATCH("api/notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: String): Response<StandardApiResponse<NotificationItem>>

    @PATCH("api/notifications/my/read-all")
    suspend fun markAllNotificationsRead(): Response<StandardApiResponse<ReadAllResult>>

    // ---------- UC22: nộp COD ----------
    @GET("api/dispatch/shipper/cod")
    suspend fun shipperCod(): Response<StandardApiResponse<ShipperCodOverview>>

    @POST("api/dispatch/shipper/cod/remit")
    suspend fun remitCod(@Body body: RemitCodBody): Response<StandardApiResponse<CodRemittance>>

    // ---------- UC23: thu nhập ----------
    @GET("api/dispatch/shipper/stats")
    suspend fun shipperStats(@Query("days") days: Int): Response<StandardApiResponse<ShipperStats>>

    // ---------- UC14: đánh giá của chính tài xế (ẩn danh Shop) ----------
    @GET("api/orders/ratings/me")
    suspend fun myRatings(): Response<StandardApiResponse<ShipperRatingSummary>>

    // ---------- UC19 / UC31: lộ trình & GPS ----------
    @GET("api/dispatch/shipper/route")
    suspend fun shipperRoute(@Query("type") type: String): Response<StandardApiResponse<OptimizedRoute>>

    @POST("api/dispatch/shipper/location")
    suspend fun sendLocation(@Body body: LocationBody): Response<StandardApiResponse<LocationAck>>
}

/** Lấy thông điệp lỗi chuẩn {status, message, data.errorCode} từ phản hồi thất bại. */
fun Response<*>.errorMessage(fallback: String = "Yêu cầu thất bại"): String {
    val raw = try { errorBody()?.string() } catch (_: Exception) { null }
    return ApiErrorParser.parse(raw, code(), fallback)
}

object ApiErrorParser {
    fun parse(rawBody: String?, httpCode: Int, fallback: String): String {
        if (rawBody.isNullOrBlank()) return "$fallback (HTTP $httpCode)"
        return try {
            val obj = JsonParser.parseString(rawBody).asJsonObject
            val message = obj.get("message")?.takeIf { !it.isJsonNull }?.asString
            // "data" có thể là null hoặc không phải object -> bỏ qua mã lỗi, vẫn giữ message
            val data = obj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
            val code = data?.get("errorCode")?.takeIf { !it.isJsonNull }?.asString
            when {
                message.isNullOrBlank() -> "$fallback (HTTP $httpCode)"
                code.isNullOrBlank() -> message
                else -> "$message ($code)"
            }
        } catch (_: Exception) {
            "$fallback (HTTP $httpCode)"
        }
    }
}

object RetrofitFactory {
    fun create(baseUrl: String, sessionManager: SessionManager): SpxApiService {
        val logging = HttpLoggingInterceptor().apply {
            // HEADERS: không log nội dung ảnh multipart / file tải về
            level = HttpLoggingInterceptor.Level.HEADERS
            // Không in JWT ra logcat
            redactHeader("Authorization")
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val token = sessionManager.getToken()
                val reqBuilder = original.newBuilder()
                if (!token.isNullOrBlank()) {
                    reqBuilder.header("Authorization", "Bearer $token")
                }
                chain.proceed(reqBuilder.build())
            }
            .addInterceptor(logging)
            .build()

        return Retrofit.Builder()
            .baseUrl(WaybillUiHelper.normalizeBaseUrl(baseUrl))
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(SpxApiService::class.java)
    }
}
