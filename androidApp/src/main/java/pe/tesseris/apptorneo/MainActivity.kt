package pe.tesseris.apptorneo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pe.tesseris.apptorneo.ui.AppScreen
import pe.tesseris.apptorneo.ui.TorneoTheme
import pe.tesseris.apptorneo.ui.TorneoViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as TorneoApp
        val vm: TorneoViewModel by viewModels { TorneoViewModel.factory(app.container.api, app.container.session) }
        setContent {
            TorneoTheme {
                val state by vm.state.collectAsStateWithLifecycle()
                AppScreen(vm, state)
            }
        }
    }
}
