package pe.tesseris.apptorneo.data

import android.content.Context
import pe.tesseris.apptorneo.BuildConfig

class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("torneo", Context.MODE_PRIVATE)

    var token: String?
        get() = prefs.getString("token", null)
        set(value) { prefs.edit().putString("token", value).apply() }

    var role: String?
        get() = prefs.getString("role", null)
        set(value) { prefs.edit().putString("role", value).apply() }

    var baseUrl: String
        get() = prefs.getString("baseUrl", null) ?: BuildConfig.DEFAULT_API_URL
        set(value) { prefs.edit().putString("baseUrl", value.trim().trimEnd('/')).apply() }

    fun saveAuth(token: String, role: String) {
        this.token = token
        this.role = role
    }

    fun clear() {
        prefs.edit().remove("token").remove("role").apply()
    }
}
