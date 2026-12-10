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

    var organizerToken: String?
        get() = prefs.getString("organizerToken", null) ?: if (role == "ORGANIZADOR") token else null
        set(value) { prefs.edit().putString("organizerToken", value).apply() }

    var judgeToken: String?
        get() = prefs.getString("judgeToken", null)
        set(value) { prefs.edit().putString("judgeToken", value).apply() }

    var baseUrl: String
        get() = prefs.getString("baseUrl", null) ?: BuildConfig.DEFAULT_API_URL
        set(value) { prefs.edit().putString("baseUrl", value.trim().trimEnd('/')).apply() }

    val hasOrganizer: Boolean get() = !organizerToken.isNullOrBlank()

    fun saveOrganizer(token: String) {
        organizerToken = token
        this.token = token
        role = "ORGANIZADOR"
    }

    fun saveJudge(token: String) {
        judgeToken = token
        this.token = token
        role = "JUEZ"
    }

    fun saveAuth(token: String, role: String) {
        if (role == "JUEZ") saveJudge(token) else saveOrganizer(token)
    }

    fun useOrganizer(): Boolean {
        val t = organizerToken ?: return false
        token = t
        role = "ORGANIZADOR"
        return true
    }

    fun backToWelcome() {
        token = organizerToken
        role = if (organizerToken != null) "ORGANIZADOR" else null
    }

    fun clear() {
        prefs.edit()
            .remove("token")
            .remove("role")
            .remove("organizerToken")
            .remove("judgeToken")
            .apply()
    }
}
