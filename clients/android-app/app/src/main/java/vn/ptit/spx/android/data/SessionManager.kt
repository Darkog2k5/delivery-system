package vn.ptit.spx.android.data

import android.content.Context
import vn.ptit.spx.android.BuildConfig

class SessionManager(context: Context) {
    private val prefs = context.getSharedPreferences("fdeli_app_prefs", Context.MODE_PRIVATE)

    fun saveSession(token: String, user: UserDto) {
        prefs.edit()
            .putString("jwt_token", token)
            .putString("user_code", user.userCode)
            .putString("full_name", user.fullName)
            .putString("phone", user.phone)
            .putString("role", user.role)
            .putString("hub_code", user.hubCode ?: "HUB-Q1")
            .putString("default_address", user.defaultAddress ?: "120 Lê Lợi")
            .apply()
    }

    fun getToken(): String? = prefs.getString("jwt_token", null)
    fun getUserCode(): String? = prefs.getString("user_code", null)
    fun getFullName(): String? = prefs.getString("full_name", null)
    fun getPhone(): String? = prefs.getString("phone", null)
    fun getRole(): String? = prefs.getString("role", null)
    fun getHubCode(): String? = prefs.getString("hub_code", "HUB-Q1")
    fun getDefaultAddress(): String? = prefs.getString("default_address", "120 Lê Lợi")

    fun saveGatewayUrl(url: String) {
        prefs.edit().putString("gateway_url", url).apply()
    }

    fun getGatewayUrl(): String =
        prefs.getString("gateway_url", BuildConfig.DEFAULT_GATEWAY_URL)
            ?: BuildConfig.DEFAULT_GATEWAY_URL

    fun clearSession() {
        prefs.edit()
            .remove("jwt_token")
            .remove("user_code")
            .remove("full_name")
            .remove("phone")
            .remove("role")
            .remove("hub_code")
            .remove("default_address")
            .apply()
    }
}
