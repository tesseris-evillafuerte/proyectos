package pe.tesseris.apptorneo.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pe.tesseris.apptorneo.data.CreateTournamentIn
import pe.tesseris.apptorneo.data.Participant
import pe.tesseris.apptorneo.data.PhaseConfig
import pe.tesseris.apptorneo.data.isFiltros
import pe.tesseris.apptorneo.data.phaseEs
import pe.tesseris.apptorneo.data.selectionEs
import pe.tesseris.apptorneo.data.sizeLine
import pe.tesseris.apptorneo.data.startsWithFiltros
import pe.tesseris.apptorneo.data.statusEs
import pe.tesseris.apptorneo.data.unitNotOpen
import pe.tesseris.apptorneo.data.unitPlural
import pe.tesseris.apptorneo.data.unitSingular
import pe.tesseris.apptorneo.data.unitTitle
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL

@Composable
fun AppScreen(vm: TorneoViewModel, state: UiState) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Paper)
            .padding(20.dp),
    ) {
        if (state.dest != Dest.Welcome) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Torneo", style = MaterialTheme.typography.titleLarge)
                if (state.me != null) TextButton(onClick = vm::logout) { Text("Salir", color = Ink) }
            }
        }
        if (state.loading) {
            CircularProgressIndicator(color = Ink, modifier = Modifier.align(Alignment.CenterHorizontally).padding(8.dp))
        }
        state.error?.let { Banner(it, true) { vm.clearMessage() } }
        state.notice?.let { Banner(it, false) { vm.clearMessage() } }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(
                    if (state.dest == Dest.Inscriptions || state.dest == Dest.RetaOMuere) Modifier
                    else Modifier.verticalScroll(rememberScrollState()),
                ),
        ) {
            when (state.dest) {
                Dest.Welcome -> Welcome(vm)
                Dest.OrgLogin -> OrgLogin(vm, state)
                Dest.JudgeJoin -> JudgeJoin(vm, state)
                Dest.OrgHub -> OrgHub(vm)
                Dest.Create -> Create(vm)
                Dest.Tournaments -> Tournaments(vm, state)
                Dest.Home -> TournamentHome(vm, state)
                Dest.Inscriptions -> Inscriptions(vm, state)
                Dest.AddMc -> AddMc(vm, state)
                Dest.Bracket -> PhaseGroups(vm, state)
                Dest.EscogeNumero -> EscogeNumero(vm, state)
                Dest.RetaOMuere -> RetaOMuere(vm, state)
                Dest.Battle -> BattleOrg(vm, state)
                Dest.JudgeGroups -> JudgeGroups(vm, state)
                Dest.Judge -> Judge(vm, state)
            }
        }
    }
}

@Composable
private fun Banner(text: String, error: Boolean, onClose: () -> Unit) {
    Text(
        text,
        color = if (error) MaterialTheme.colorScheme.error else Mint,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (error) Card else Card)
            .border(1.dp, Line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClose)
            .padding(12.dp),
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Welcome(vm: TorneoViewModel) {
    Spacer(Modifier.height(48.dp))
    Text("Torneo", style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(28.dp))
    Choice("Organizador") { vm.enterOrganizer() }
    Spacer(Modifier.height(12.dp))
    Choice("Juez") { vm.go(Dest.JudgeJoin) }
}

@Composable
private fun OrgLogin(vm: TorneoViewModel, state: UiState) {
    var orgName by remember { mutableStateOf("") }
    var orgPhone by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf(state.demoOtp.orEmpty()) }
    var url by remember { mutableStateOf(state.baseUrl) }
    TextButton(onClick = { vm.go(Dest.Welcome) }) { Text("Volver") }
    Text("Organizador", style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(orgName, { orgName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre") })
    OutlinedTextField(orgPhone, { orgPhone = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Celular") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
    Button(onClick = { vm.requestOtp(orgPhone, orgName) }, colors = primaryBtn(), modifier = Modifier.fillMaxWidth()) { Text("Pedir código") }
    OutlinedTextField(otp, { otp = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Código") })
    Button(onClick = { vm.verifyOtp(orgPhone, otp.ifBlank { state.demoOtp.orEmpty() }) }, colors = primaryBtn(), modifier = Modifier.fillMaxWidth()) { Text("Entrar") }
    Spacer(Modifier.height(24.dp))
    OutlinedTextField(url, { url = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Servidor") })
    TextButton(onClick = { vm.setBaseUrl(url) }) { Text("Usar este servidor") }
}

@Composable
private fun JudgeJoin(vm: TorneoViewModel, state: UiState) {
    var jPhone by remember { mutableStateOf("") }
    var jPin by remember { mutableStateOf("") }
    var jAlias by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(state.baseUrl) }
    TextButton(onClick = { vm.go(Dest.Welcome) }) { Text("Volver") }
    Text("Juez", style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(jPhone, { jPhone = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Celular del organizador") })
    OutlinedTextField(jPin, { jPin = it }, modifier = Modifier.fillMaxWidth(), label = { Text("PIN") })
    OutlinedTextField(jAlias, { jAlias = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Tu alias") })
    Button(onClick = { vm.joinJudge(jPhone, jPin, jAlias) }, colors = primaryBtn(), modifier = Modifier.fillMaxWidth()) { Text("Entrar") }
    Spacer(Modifier.height(24.dp))
    OutlinedTextField(url, { url = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Servidor") })
    TextButton(onClick = { vm.setBaseUrl(url) }) { Text("Usar este servidor") }
}

@Composable
private fun OrgHub(vm: TorneoViewModel) {
    TextButton(onClick = { vm.go(Dest.Welcome) }) { Text("Volver") }
    Text("Organizador", style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(28.dp))
    Choice("Crear torneo") { vm.go(Dest.Create) }
    Spacer(Modifier.height(12.dp))
    Choice("Torneos") { vm.loadTournaments() }
}

@Composable
private fun Tournaments(vm: TorneoViewModel, state: UiState) {
    TextButton(onClick = { vm.go(Dest.OrgHub) }) { Text("Volver") }
    Text("Torneos", style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(12.dp))
    state.tournaments.forEach { t ->
        CardBox {
            Text(t.name, style = MaterialTheme.typography.titleLarge)
            Text(statusEs(t.status), color = Muted)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { vm.openTournament(t.id) }, colors = primaryBtn(), modifier = Modifier.fillMaxWidth()) { Text("Entrar") }
        }
        Spacer(Modifier.height(8.dp))
    }
    if (state.tournaments.isEmpty()) Text("Todavía no tienes torneos.", color = Muted)
}

private data class PhaseDraft(
    val type: String,
    val enabled: Boolean,
    val groupSize: String,
    val advance: String,
    val replicas: String,
    val selection: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Create(vm: TorneoViewModel) {
    var name by remember { mutableStateOf("Punto Final") }
    var drafts by remember {
        mutableStateOf(
            listOf(
                PhaseDraft("FILTROS", true, "4", "2", "3", "PUNTAJE"),
                PhaseDraft("OCTAVOS", true, "3", "1", "3", "SELECCION_DIRECTA"),
                PhaseDraft("CUARTOS", true, "2", "1", "3", "SELECCION_DIRECTA"),
                PhaseDraft("SEMIS", true, "2", "1", "3", "SELECCION_DIRECTA"),
                PhaseDraft("FINAL", true, "2", "1", "3", "SELECCION_DIRECTA"),
            ),
        )
    }
    TextButton(onClick = { vm.go(Dest.OrgHub) }) { Text("Volver") }
    Text("Crear torneo", style = MaterialTheme.typography.headlineLarge)
    OutlinedTextField(name, { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre") })
    Spacer(Modifier.height(12.dp))
    drafts.forEachIndexed { idx, d ->
        CardBox {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(phaseEs(d.type), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { drafts = drafts.toMutableList().also { it[idx] = d.copy(enabled = !d.enabled) } }) {
                    Text(if (d.enabled) "Incluida" else "No")
                }
            }
            if (d.enabled) {
                Select(if (isFiltros(d.type)) "MCs por grupo" else "MCs por llave", d.groupSize, listOf("2", "3", "4", "5", "6").map { it to it }) {
                    val g = it.toInt()
                    val adv = d.advance.toInt().coerceAtMost(g - 1).coerceAtLeast(1)
                    drafts = drafts.toMutableList().also { list -> list[idx] = d.copy(groupSize = it, advance = adv.toString()) }
                }
                Select("Cuántos pasan", d.advance, (1 until d.groupSize.toInt()).map { it.toString() to it.toString() }) {
                    drafts = drafts.toMutableList().also { list -> list[idx] = d.copy(advance = it) }
                }
                Select("Réplicas", d.replicas, listOf("1", "2", "3", "4").map { it to it }) {
                    drafts = drafts.toMutableList().also { list -> list[idx] = d.copy(replicas = it) }
                }
                Select("Selección", d.selection, listOf("PUNTAJE" to "Puntaje", "SELECCION_DIRECTA" to "Selección directa")) {
                    drafts = drafts.toMutableList().also { list -> list[idx] = d.copy(selection = it) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    Button(
        onClick = {
            vm.create(
                CreateTournamentIn(
                    name = name,
                    phases = drafts.map {
                        PhaseConfig(it.type, it.enabled, it.groupSize.toInt(), it.advance.toInt(), it.replicas.toInt(), it.selection)
                    },
                ),
            )
        },
        colors = pinkBtn(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Crear") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TournamentHome(vm: TorneoViewModel, state: UiState) {
    val t = state.tournament ?: return
    TextButton(onClick = { vm.loadTournaments() }) { Text("Volver") }
    Text(t.name, style = MaterialTheme.typography.headlineLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(statusEs(t.status))
        Pill("PIN ${t.pinDemo ?: "••••"}")
    }
    Text("Celular jueces: ${t.organizerPhone}", color = Muted)
    Spacer(Modifier.height(8.dp))
    if (t.status == "BORRADOR") Button(onClick = vm::publish, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Publicar") }
    if (t.status == "INSCRIPCION" && !t.startsWithFiltros()) Button(onClick = vm::closeInscription, colors = goldBtn(), modifier = Modifier.fillMaxWidth()) { Text("Cerrar inscripción") }
    if (t.status == "INSCRIPCION_CERRADA") Button(onClick = vm::startTournament, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Arrancar torneo") }
    Spacer(Modifier.height(16.dp))
    Choice("Inscripciones") { vm.openInscriptions() }
    Spacer(Modifier.height(12.dp))
    val phases = t.phasesConfig.filter { it.enabled }.ifEmpty { state.bracket?.phases?.map { PhaseConfig(it.type, true, it.groupSize, it.advanceCount, it.replicaCount, it.selectionType) }.orEmpty() }
    phases.forEach { ph ->
        val phaseId = state.bracket?.phases?.firstOrNull { it.type == ph.type }?.id
        CardBox(onClick = { if (phaseId != null) vm.openPhase(phaseId) }) {
            Text(phaseEs(ph.type), style = MaterialTheme.typography.titleLarge)
            Text(sizeLine(ph.type, ph.groupSize, ph.advanceCount, ph.selectionType), color = Muted)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Inscriptions(vm: TorneoViewModel, state: UiState) {
    val t = state.tournament ?: return
    val canEditInsc = if (t.startsWithFiltros()) !t.filtersLocked else t.status == "INSCRIPCION"
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = { vm.go(Dest.Home) }) { Text("Volver") }
        Text("Inscripciones", style = MaterialTheme.typography.headlineLarge)
        if (canEditInsc) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = { vm.openAddMc() }, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Agregar") }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (state.participants.isEmpty()) Text("Nadie inscrito todavía.", color = Muted)
            state.participants.forEachIndexed { i, p ->
                CardBox {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(28.dp))
                        Avatar(p, state.baseUrl)
                        Spacer(Modifier.width(12.dp))
                        Text(p.artisticName, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        if (canEditInsc) {
                            TextButton(onClick = { vm.removeMc(p.id) }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun AddMc(vm: TorneoViewModel, state: UiState) {
    var n by remember { mutableStateOf("") }
    var c by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    val cameraUri = remember { mutableStateOf<Uri?>(null) }
    val photoChooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data
            ?: result.data?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: cameraUri.value
        if (uri != null) photo = encodePhoto(ctx, uri)
    }
    lateinit var openChooser: () -> Unit
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { openChooser() }
    openChooser = {
        val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
        val file = File.createTempFile("mc_", ".jpg", dir)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.photos", file)
        cameraUri.value = uri
        val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.packageManager.queryIntentActivities(camera, PackageManager.MATCH_DEFAULT_ONLY).forEach {
            ctx.grantUriPermission(
                it.activityInfo.packageName,
                uri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val gallery = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        val pick = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply { type = "image/*" }
        val chooser = Intent.createChooser(gallery, "Foto").apply {
            putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camera, pick))
        }
        photoChooser.launch(chooser)
    }
    TextButton(onClick = { vm.go(Dest.Inscriptions) }) { Text("Volver") }
    Text("Agregar", style = MaterialTheme.typography.headlineLarge)
    OutlinedTextField(n, { n = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre artístico") })
    OutlinedTextField(c, { c = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Celular (opcional)") })
    OutlinedButton(
        onClick = {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                camPerm.launch(Manifest.permission.CAMERA)
            } else {
                openChooser()
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (photo == null) "Foto: cámara o archivo" else "Foto lista") }
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = { if (n.isNotBlank()) vm.addMc(n, c.ifBlank { null }, photo) },
        colors = pinkBtn(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Agregar") }
}

@Composable
private fun PhaseGroups(vm: TorneoViewModel, state: UiState) {
    val br = state.bracket ?: return
    val ph = br.phases.firstOrNull { it.id == state.selectedPhaseId } ?: br.phases.firstOrNull()
    TextButton(onClick = { vm.go(Dest.Home) }) { Text("Volver") }
    val phaseType = ph?.type ?: ""
    Text(phaseEs(phaseType), style = MaterialTheme.typography.headlineLarge)
    if (ph != null) Text(sizeLine(ph.type, ph.groupSize, ph.advanceCount, ph.selectionType), color = Muted)
    Spacer(Modifier.height(12.dp))
    val groups = br.battles.filter { ph == null || it.phase.id == ph.id }
    val filtersLocked = br.tournament.filtersLocked
    val groupedIds = groups.flatMap { b -> if (b.mcs.isNotEmpty()) b.mcs else listOfNotNull(b.mcA, b.mcB) }.map { it.id }.toSet()
    val leftover = state.participants.filter { it.id !in groupedIds }
    if (phaseType == "FILTROS" && !filtersLocked) {
        Text("Arma los grupos. Puedes cambiarlos e inscribir más MCs hasta cerrar filtros.", color = Muted)
        Spacer(Modifier.height(8.dp))
        Button(onClick = { vm.formFiltros("CHOCOLATEAR") }, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Chocolatear") }
        Button(onClick = { vm.openEscogeNumero() }, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Escoge por número") }
        Button(onClick = { vm.openRetaOMuere() }, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Reta o muere") }
        if (groups.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = { vm.closeFilters() }, colors = goldBtn(), modifier = Modifier.fillMaxWidth()) { Text("Cerrar filtros") }
        }
        Spacer(Modifier.height(12.dp))
    } else if (groups.isEmpty()) {
        Text("Todavía no hay ${unitPlural(phaseType)}. Cierra la inscripción o termina la fase anterior.", color = Muted)
    }
    if (phaseType == "FILTROS" && leftover.isNotEmpty()) {
        CardBox {
            Text("Sin grupo", style = MaterialTheme.typography.titleLarge)
            leftover.forEach { mc ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(mc, state.baseUrl)
                    Spacer(Modifier.width(12.dp))
                    Text(mc.artisticName, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    groups.forEachIndexed { i, b ->
            val members = if (b.mcs.isNotEmpty()) b.mcs else listOfNotNull(b.mcA, b.mcB)
            CardBox {
                Text(unitTitle(phaseType, i + 1), style = MaterialTheme.typography.titleLarge)
                if (members.isEmpty()) Text("BYE", color = Muted)
                members.forEach { mc ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(mc, state.baseUrl)
                        Spacer(Modifier.width(12.dp))
                        Text(mc.artisticName, style = MaterialTheme.typography.titleLarge)
                    }
                }
                val ready = b.battle.status == "PENDIENTE" && members.size >= 2 && br.tournament.status == "EN_CURSO" &&
                    (phaseType != "FILTROS" || filtersLocked)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (ready) {
                        Button(onClick = { vm.openBattle(b.battle.id) }, colors = pinkBtn()) { Text("Abrir") }
                    } else {
                        OutlinedButton(onClick = { vm.showBattle(b.battle.id) }) { Text("Ver") }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
}

@Composable
private fun EscogeNumero(vm: TorneoViewModel, state: UiState) {
    val people = state.participants
    val size = state.bracket?.phases?.firstOrNull { it.type == "FILTROS" }?.groupSize
        ?: state.tournament?.filterGroupSize?.coerceAtLeast(2) ?: 4
    var groups by remember { mutableStateOf(listOf<List<String>>()) }
    var current by remember { mutableStateOf(listOf<String>()) }
    var number by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val taken = (groups.flatten() + current).toSet()
    fun numOf(id: String) = people.indexOfFirst { it.id == id } + 1
    fun addNumber() {
        val n = number.trim().toIntOrNull()
        if (n == null || n !in 1..people.size) {
            localError = "Ese número no está en la lista."
            return
        }
        val p = people[n - 1]
        if (p.id in taken) {
            localError = "Ese número ya está en un grupo."
            return
        }
        val next = current + p.id
        val leftover = people.size - taken.size - 1
        if (next.size >= size || leftover == 0) {
            groups = groups + listOf(next)
            current = emptyList()
        } else {
            current = next
        }
        number = ""
        localError = null
    }
    val draft = groups + listOfNotNull(current.takeIf { it.isNotEmpty() })
    val ready = draft.flatten().toSet() == people.map { it.id }.toSet() && people.size >= 2
    TextButton(onClick = { vm.go(Dest.Bracket) }) { Text("Volver") }
    Text("Escoge por número", style = MaterialTheme.typography.headlineLarge)
    Text("Grupos de $size. Elige el número; al sumarlo ves foto y nombre.", color = Muted)
    Spacer(Modifier.height(8.dp))
    if (localError != null) Text(localError!!, color = MaterialTheme.colorScheme.error)
    draft.forEachIndexed { i, g ->
        CardBox {
            Text("Grupo ${i + 1}", style = MaterialTheme.typography.titleLarge)
            g.forEach { id ->
                val p = people.firstOrNull { it.id == id } ?: return@forEach
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${numOf(id)}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(28.dp))
                    Avatar(p, state.baseUrl)
                    Spacer(Modifier.width(12.dp))
                    Text(p.artisticName, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    val remainingNums = people.mapIndexedNotNull { i, p -> if (p.id !in taken) (i + 1).toString() else null }
    if (remainingNums.isNotEmpty()) Text("Quedan: ${remainingNums.joinToString(", ")}", color = Muted)
    if (!ready) {
        OutlinedTextField(
            number,
            { number = it.filter { ch -> ch.isDigit() } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Número") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Button(onClick = { addNumber() }, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Sumar al grupo") }
    }
    if (ready) {
        Spacer(Modifier.height(8.dp))
        Button(onClick = { vm.formFiltros("ESCOGE_POR_NUMERO", draft) }, colors = goldBtn(), modifier = Modifier.fillMaxWidth()) { Text("Armar grupos") }
    }
}

@Composable
private fun RetaOMuere(vm: TorneoViewModel, state: UiState) {
    val people = state.participants
    val size = state.bracket?.phases?.firstOrNull { it.type == "FILTROS" }?.groupSize
        ?: state.tournament?.filterGroupSize?.coerceAtLeast(2) ?: 4
    var groups by remember { mutableStateOf(listOf<List<String>>()) }
    var callerId by remember { mutableStateOf<String?>(null) }
    var checked by remember { mutableStateOf(setOf<String>()) }
    var number by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val taken = (groups.flatten() + listOfNotNull(callerId)).toSet()
    fun numOf(id: String) = people.indexOfFirst { it.id == id } + 1
    val caller = people.firstOrNull { it.id == callerId }
    val pool = people.filter { it.id !in taken }
    fun confirmGroup() {
        val cid = callerId ?: return
        val g = listOf(cid) + checked.toList()
        groups = groups + listOf(g)
        callerId = null
        checked = emptySet()
        number = ""
        localError = null
    }
    val leftoverAfterGroups = people.filter { it.id !in groups.flatten() }
    val autoLast = leftoverAfterGroups.size == 1
    val draft = groups + if (autoLast) listOf(leftoverAfterGroups.map { it.id }) else emptyList()
    val ready = draft.flatten().toSet() == people.map { it.id }.toSet() && people.size >= 2 && callerId == null
    val need = (size - 1).coerceAtLeast(0)
    val lastShort = pool.size <= need
    val canConfirm = caller != null && if (lastShort) checked.size == pool.size else checked.size == need
    @Composable
    fun GroupCards() {
        groups.forEachIndexed { i, g ->
            CardBox {
                Text("Grupo ${i + 1}", style = MaterialTheme.typography.titleLarge)
                g.forEach { id ->
                    val mc = people.firstOrNull { it.id == id }
                    if (mc != null) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${numOf(id)}", modifier = Modifier.width(28.dp))
                            Avatar(mc, state.baseUrl)
                            Spacer(Modifier.width(12.dp))
                            Text(mc.artisticName, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = { vm.go(Dest.Bracket) }) { Text("Volver") }
        Text("Reta o muere", style = MaterialTheme.typography.headlineLarge)
        if (caller == null) {
            Text("Se llama un número. Ese MC marca a los demás hasta completar el grupo de $size.", color = Muted)
        } else {
            Text("N° ${numOf(caller.id)} elige su grupo", color = Muted)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${numOf(caller.id)}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(28.dp))
                Avatar(caller, state.baseUrl)
                Spacer(Modifier.width(12.dp))
                Text(caller.artisticName, style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { if (canConfirm) confirmGroup() else localError = "Marca a ${if (lastShort) "todos los que quedan" else "$need"}." },
                colors = pinkBtn(),
                modifier = Modifier.fillMaxWidth(),
                enabled = canConfirm,
            ) { Text("Cerrar grupo") }
        }
        Spacer(Modifier.height(8.dp))
        if (localError != null) Text(localError!!, color = MaterialTheme.colorScheme.error)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            GroupCards()
            if (ready) {
                Button(onClick = { vm.formFiltros("RETA_O_MUERE", draft) }, colors = goldBtn(), modifier = Modifier.fillMaxWidth()) { Text("Armar grupos") }
            } else if (caller == null) {
                val remainingNums = people.mapIndexedNotNull { i, p -> if (p.id !in groups.flatten()) (i + 1).toString() else null }
                Text("Quedan: ${remainingNums.joinToString(", ")}", color = Muted)
                OutlinedTextField(
                    number,
                    { number = it.filter { ch -> ch.isDigit() } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Número") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Button(
                    onClick = {
                        val n = number.trim().toIntOrNull()
                        if (n == null || n !in 1..people.size) {
                            localError = "Ese número no está en la lista."
                            return@Button
                        }
                        val p = people[n - 1]
                        if (p.id in groups.flatten()) {
                            localError = "Ese número ya está en un grupo."
                            return@Button
                        }
                        val rest = people.filter { it.id !in groups.flatten() && it.id != p.id }
                        if (rest.isEmpty()) {
                            groups = groups + listOf(listOf(p.id))
                            number = ""
                            localError = null
                        } else {
                            callerId = p.id
                            checked = emptySet()
                            number = ""
                            localError = null
                        }
                    },
                    colors = pinkBtn(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Llamar número") }
            } else {
                pool.forEach { mc ->
                    val on = mc.id in checked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (on) Glow.copy(alpha = 0.12f) else Card)
                            .border(1.dp, if (on) Glow else Line, RoundedCornerShape(16.dp))
                            .clickable {
                                checked = if (on) checked - mc.id else {
                                    if (!lastShort && checked.size >= need) checked else checked + mc.id
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${numOf(mc.id)}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(28.dp))
                        Avatar(mc, state.baseUrl)
                        Spacer(Modifier.width(12.dp))
                        Text(mc.artisticName, style = MaterialTheme.typography.titleLarge)
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun BattleOrg(vm: TorneoViewModel, state: UiState) {
    val v = state.battle ?: return
    val b = v.battle
    Text(phaseEs(v.phase.type), style = MaterialTheme.typography.headlineLarge)
    Text(selectionEs(v.selectionType ?: v.filterAdvanceMode ?: "PUNTAJE"), color = Ink)
    Text("${v.clock?.remainingS ?: 60}s", color = Ink, fontSize = 56.sp)
    Text(if (v.isFilterGroup) "Faltan ${v.missingJudgeIds.size} votos" else "Réplica ${b.currentReplica} de ${v.replicaCount} · faltan ${v.missingJudgeIds.size} votos")
    Row {
        Button(onClick = { vm.clock(true) }, colors = pinkBtn()) { Text("Reloj") }
        Spacer(Modifier.padding(6.dp))
        OutlinedButton(onClick = { vm.clock(false) }) { Text("Pausa") }
    }
    Spacer(Modifier.height(12.dp))
    if (v.isFilterGroup) {
        v.mcs.forEach { mc ->
            Text("${mc.artisticName}  ${v.totalsByMc[mc.id] ?: 0.0}")
        }
        if ((v.selectionType ?: v.filterAdvanceMode) == "SELECCION_DIRECTA" || v.filterAdvanceMode == "DECISION_POR_FILTRO") {
            if (v.needsOrganizerTiebreak) {
                Text("Empate. Elige quién pasa.")
                v.mcs.forEach { mc ->
                    Button(onClick = { vm.confirm(passIds = listOf(mc.id)) }, colors = goldBtn()) { Text("Pasa ${mc.artisticName}") }
                }
            } else if (v.suggestedPassIds.isNotEmpty()) {
                Button(onClick = { vm.confirm(passIds = v.suggestedPassIds) }, colors = pinkBtn()) { Text("Confirmar quién pasa") }
            }
        } else if (v.missingJudgeIds.isEmpty() && v.scores.isNotEmpty()) {
            Button(onClick = { vm.confirm() }, colors = pinkBtn()) { Text("Cerrar ${unitSingular(v.phase.type)}") }
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(v.mcA?.artisticName ?: "—", style = MaterialTheme.typography.titleLarge)
                Text("${b.replicaWinsA}", color = Ink, fontSize = 32.sp)
            }
            Text("VS")
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(v.mcB?.artisticName ?: "—", style = MaterialTheme.typography.titleLarge)
                Text("${b.replicaWinsB}", color = Ink, fontSize = 32.sp)
            }
        }
        if (v.needsOrganizerTiebreak) {
            Text("Empate. Elige ganador (desempate del organizador).")
            Button(onClick = { vm.confirm(v.mcA?.id) }, colors = goldBtn()) { Text("Gana ${v.mcA?.artisticName}") }
            Button(onClick = { vm.confirm(v.mcB?.id) }, colors = goldBtn()) { Text("Gana ${v.mcB?.artisticName}") }
        } else if (v.suggestedWinnerId != null) {
            Button(onClick = { vm.confirm() }, colors = pinkBtn()) { Text("Confirmar ganador") }
        }
    }
    var reason by remember { mutableStateOf("Error de mesa") }
    OutlinedTextField(reason, { reason = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Motivo si anulas") })
    OutlinedButton(onClick = { vm.annul(reason) }) { Text("Anular batalla") }
    TextButton(onClick = { vm.go(Dest.Bracket) }) { Text("Volver a ${unitPlural(v.phase.type)}") }
}

@Composable
private fun JudgeGroups(vm: TorneoViewModel, state: UiState) {
    val t = state.tournament ?: state.me?.tournament
    val br = state.bracket
    val groups = br?.battles?.let { battles ->
        val live = battles.filter { it.battle.status == "ABIERTA" }
        val pending = battles.filter { it.battle.status == "PENDIENTE" }
        when {
            live.isNotEmpty() -> live
            pending.isNotEmpty() -> pending
            else -> battles
        }
    }.orEmpty()
    val phaseType = groups.firstOrNull()?.phase?.type ?: br?.phases?.firstOrNull()?.type.orEmpty()
    Text(if (isFiltros(phaseType)) "Grupos" else "Llaves", style = MaterialTheme.typography.headlineLarge)
    if (t != null) Text(t.name, color = Muted)
    Spacer(Modifier.height(12.dp))
    if (groups.isEmpty()) {
        Text("Todavía no hay ${unitPlural(phaseType)}.", color = Muted)
    } else {
        groups.forEachIndexed { i, b ->
            val members = if (b.mcs.isNotEmpty()) b.mcs else listOfNotNull(b.mcA, b.mcB)
            CardBox(onClick = { vm.openJudgeGroup(b.battle.id) }) {
                Text(unitTitle(b.phase.type, i + 1), style = MaterialTheme.typography.titleLarge)
                if (members.isEmpty()) Text("BYE", color = Muted)
                members.forEach { mc ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(mc, state.baseUrl)
                        Spacer(Modifier.width(12.dp))
                        Text(mc.artisticName, style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Judge(vm: TorneoViewModel, state: UiState) {
    val t = state.me?.tournament
    val v = state.battle
    val phaseType = v?.phase?.type.orEmpty()
    TextButton(onClick = vm::loadJudgeGroups) { Text(if (isFiltros(phaseType) || phaseType.isBlank()) "Grupos" else "Llaves") }
    Text("Juez ${state.me?.judge?.alias ?: ""}", style = MaterialTheme.typography.headlineLarge)
    Text(t?.name ?: "", color = Muted)
    if (v == null) {
        Text(unitNotOpen(phaseType), color = Muted)
        return
    }
    val last = v.battle.currentReplica >= v.replicaCount
    val already = v.scores.any { it.judgeId == state.me?.judge?.id && it.replicaN == v.battle.currentReplica }
    val names = (if (v.mcs.isNotEmpty()) v.mcs else listOfNotNull(v.mcA, v.mcB)).joinToString(" vs ") { it.artisticName }
    Text(names, style = MaterialTheme.typography.titleLarge)
    Text("Réplica ${v.battle.currentReplica} / ${v.replicaCount}")
    Text("${v.clock?.remainingS ?: "—"}s", color = Ink, fontSize = 48.sp)
    if (already) {
        Text("Voto cerrado. Esperando al resto del panel.", color = Muted)
    } else if (v.isFilterGroup && (v.selectionType == "PUNTAJE" || v.filterAdvanceMode == "PUNTAJE")) {
        val scores = remember(v.mcs) { v.mcs.associate { it.id to mutableStateOf("8") } }
        v.mcs.forEach { mc ->
            val st = scores[mc.id]!!
            OutlinedTextField(st.value, { st.value = it }, label = { Text("${mc.artisticName} 0–10") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        Button(onClick = { vm.voteFilterScores(scores.mapValues { it.value.value.toDoubleOrNull() ?: 0.0 }) }, colors = pinkBtn()) { Text("Cerrar puntaje") }
    } else if (v.isFilterGroup) {
        var picked by remember { mutableStateOf(setOf<String>()) }
        val n = v.advanceCount.coerceAtLeast(1)
        Text("Marca quién pasa (pasan $n).")
        v.mcs.forEach { mc ->
            val on = mc.id in picked
            Button(
                onClick = { picked = if (on) picked - mc.id else (picked + mc.id).take(n).toSet() },
                colors = if (on) goldBtn() else pinkBtn(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (on) "Pasa: ${mc.artisticName}" else mc.artisticName) }
        }
        Button(onClick = { vm.voteFilterPass(picked.toList()) }, colors = mintBtn()) { Text("Cerrar decisión") }
        if (last) Text("Última réplica: no hay réplica extra.", color = Muted)
        else Button(onClick = { vm.voteDirect("REPLICA") }, colors = goldBtn(), modifier = Modifier.fillMaxWidth()) { Text("Réplica extra") }
    } else if (v.scoringMode == "NUMERICO") {
        var a by remember { mutableStateOf("8") }
        var b by remember { mutableStateOf("8") }
        OutlinedTextField(a, { a = it }, label = { Text("${v.mcA?.artisticName} 0–10") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        OutlinedTextField(b, { b = it }, label = { Text("${v.mcB?.artisticName} 0–10") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Button(onClick = { vm.voteNumeric(a.toDoubleOrNull() ?: 0.0, b.toDoubleOrNull() ?: 0.0) }, colors = pinkBtn()) { Text("Cerrar voto") }
    } else {
        Button(onClick = { vm.voteDirect("A") }, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Gana ${v.mcA?.artisticName}") }
        Button(onClick = { vm.voteDirect("B") }, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Gana ${v.mcB?.artisticName}") }
        if (last) Text("Última réplica: no hay réplica extra.")
        else Button(onClick = { vm.voteDirect("REPLICA") }, colors = goldBtn(), modifier = Modifier.fillMaxWidth()) { Text("Réplica extra") }
    }
}

private val AvatarPalette = listOf(
    Color(0xFF5B8A72),
    Color(0xFF6B6E9B),
    Color(0xFFB07A4A),
    Color(0xFF8A5B6A),
    Color(0xFF4A7A8A),
    Color(0xFF8A7A4A),
    Color(0xFF6A5B8A),
    Color(0xFF5B7A5B),
)

private fun avatarColor(key: String): Color {
    val h = key.hashCode()
    return AvatarPalette[kotlin.math.abs(h) % AvatarPalette.size]
}

private fun encodePhoto(ctx: android.content.Context, uri: Uri): String? {
    return ctx.contentResolver.openInputStream(uri)?.use { input ->
        val bmp = BitmapFactory.decodeStream(input) ?: return@use null
        val h = (480f * bmp.height / bmp.width).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bmp, 480, h, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 75, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}

@Composable
private fun Avatar(person: Participant, baseUrl: String) {
    val fill = remember(person.id, person.artisticName) { avatarColor(person.id.ifBlank { person.artisticName }) }
    val url = person.photoUrl?.let { if (it.startsWith("http")) it else baseUrl.trimEnd('/') + it }
    val bmp by produceState<Bitmap?>(null, url) {
        value = null
        if (url.isNullOrBlank()) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
    }
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(fill),
        contentAlignment = Alignment.Center,
    ) {
        val shot = bmp
        if (shot != null) {
            Image(
                shot.asImageBitmap(),
                contentDescription = person.artisticName,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.minDimension
                drawCircle(Color.White.copy(alpha = 0.92f), radius = w * 0.18f, center = Offset(w / 2f, w * 0.36f))
                drawCircle(Color.White.copy(alpha = 0.92f), radius = w * 0.34f, center = Offset(w / 2f, w * 1.08f))
            }
        }
    }
}

@Composable
private fun CardBox(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Card)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
        content = { content() },
    )
}

@Composable
private fun Pill(text: String) {
    Text(
        text,
        color = Ink,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Card)
            .border(1.dp, Line, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Select(label: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shown = options.firstOrNull { it.first == value }?.second ?: value
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            shown,
            {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier
                .menuAnchor(type = androidx.compose.material3.MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (k, v) ->
                DropdownMenuItem(text = { Text(v) }, onClick = { onPick(k); open = false })
            }
        }
    }
}

@Composable
private fun Choice(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Card)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 28.dp),
    )
}

@Composable private fun primaryBtn() = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Paper)
@Composable private fun pinkBtn() = primaryBtn()
@Composable private fun goldBtn() = primaryBtn()
@Composable private fun mintBtn() = primaryBtn()
