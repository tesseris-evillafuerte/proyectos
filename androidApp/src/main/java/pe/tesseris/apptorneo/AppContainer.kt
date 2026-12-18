package pe.tesseris.apptorneo

import android.content.Context
import pe.tesseris.apptorneo.data.ApiClient
import pe.tesseris.apptorneo.data.SessionStore

class AppContainer(context: Context) {
    val session = SessionStore(context)
    val api = ApiClient(session)
}
