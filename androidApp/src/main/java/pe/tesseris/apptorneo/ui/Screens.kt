package pe.tesseris.apptorneo.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.tesseris.apptorneo.data.CreateTournamentIn
import pe.tesseris.apptorneo.data.PatchTournamentIn
import pe.tesseris.apptorneo.data.filterAdvanceEs
import pe.tesseris.apptorneo.data.modeEs
import pe.tesseris.apptorneo.data.phaseEs
import pe.tesseris.apptorneo.data.statusEs
import java.io.ByteArrayOutputStream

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
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (state.dest) {
                Dest.Welcome -> Welcome(vm)
                Dest.OrgLogin -> OrgLogin(vm, state)
                Dest.JudgeJoin -> JudgeJoin(vm, state)
                Dest.Home -> Home(vm, state)
                Dest.Create -> Create(vm)
                Dest.Detail -> Detail(vm, state)
                Dest.Bracket -> Bracket(vm, state)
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
    Choice("Organizador") { vm.go(Dest.OrgLogin) }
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
private fun Home(vm: TorneoViewModel, state: UiState) {
    Text("Torneos", style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(8.dp))
    Button(onClick = { vm.go(Dest.Create) }, colors = primaryBtn(), modifier = Modifier.fillMaxWidth()) { Text("Configurar torneo") }
    TextButton(onClick = vm::seedDemo) { Text("Cargar ejemplo") }
    Spacer(Modifier.height(12.dp))
    state.tournaments.forEach { t ->
        CardBox(onClick = { vm.openTournament(t.id) }) {
            Text(t.name, style = MaterialTheme.typography.titleLarge)
            Text("${statusEs(t.status)} · ${t.venue}", color = Muted)
            Text("PIN ${t.pinDemo ?: "••••"}")
        }
        Spacer(Modifier.height(8.dp))
    }
    if (state.tournaments.isEmpty()) Text("Todavía no tienes torneos.", color = Muted)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Create(vm: TorneoViewModel) {
    var name by remember { mutableStateOf("Punto Final") }
    var venue by remember { mutableStateOf("Callao") }
    var date by remember { mutableStateOf("2026-12-20") }
    var mode by remember { mutableStateOf("GANADOR_DIRECTO") }
    var replicas by remember { mutableStateOf("3") }
    var judges by remember { mutableStateOf("3") }
    var phase by remember { mutableStateOf("FILTROS") }
    var size by remember { mutableStateOf("8") }
    var pin by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("3") }
    var adv by remember { mutableStateOf("PUNTAJE") }
    var pass by remember { mutableStateOf("1") }
    Text("Configura tu torneo", style = MaterialTheme.typography.headlineLarge)
    Text("Fases, réplicas, grupos y avance.", color = Muted)
    OutlinedTextField(name, { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre") })
    OutlinedTextField(venue, { venue = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Sede") })
    OutlinedTextField(date, { date = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Fecha (YYYY-MM-DD)") })
    Select("Modo de puntaje (llave)", mode, listOf("GANADOR_DIRECTO" to "Elegir ganador(es)", "NUMERICO" to "Números 0–10")) { mode = it }
    Select("Réplicas (llave)", replicas, listOf("1" to "1", "2" to "2", "3" to "3", "4" to "4")) { replicas = it }
    Select("Jueces", judges, listOf("1" to "1", "3" to "3", "5" to "5")) { judges = it }
    Select("Fase inicial", phase, listOf("FILTROS" to "Filtros", "OCTAVOS" to "Octavos", "CUARTOS" to "Cuartos", "SEMIS" to "Semis", "FINAL" to "Final")) { phase = it }
    Select("Tamaño de llave después de filtros", size, listOf("8" to "8", "16" to "16", "32" to "32")) { size = it }
    if (phase == "FILTROS") {
        Select("MCs por grupo de filtro", group, listOf("2" to "2", "3" to "3", "4" to "4", "5" to "5", "6" to "6")) { group = it }
        Select("Cómo se avanza del filtro", adv, listOf("PUNTAJE" to "Puntaje (ranking al final)", "DECISION_POR_FILTRO" to "Decisión por grupo")) { adv = it }
        if (adv == "DECISION_POR_FILTRO") {
            Select("Cuántos pasan por grupo", pass, (1 until group.toInt()).map { it.toString() to it.toString() }) { pass = it }
        }
    }
    OutlinedTextField(pin, { pin = it }, modifier = Modifier.fillMaxWidth(), label = { Text("PIN (opcional)") })
    Button(
        onClick = {
            vm.create(
                CreateTournamentIn(
                    name, venue, date, mode, replicas.toInt(), judges.toInt(), phase, size.toInt(),
                    pin.ifBlank { null }, group.toInt(), adv, pass.toInt().coerceAtMost(group.toInt() - 1),
                ),
            )
        },
        colors = pinkBtn(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Crear borrador") }
    TextButton(onClick = { vm.go(Dest.Home) }) { Text("Volver") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Detail(vm: TorneoViewModel, state: UiState) {
    val t = state.tournament ?: return
    Text(t.name, style = MaterialTheme.typography.headlineLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(statusEs(t.status))
        Pill(modeEs(t.scoringMode))
        Pill("${t.replicaCount} réplicas")
        if (t.initialPhase == "FILTROS") {
            Pill("Grupo de ${t.filterGroupSize}")
            Pill(filterAdvanceEs(t.filterAdvanceMode))
        }
    }
    Text("${t.venue} · ${t.dateIso}")
    Text("Celular jueces: ${t.organizerPhone}")
    Text("PIN: ${t.pinDemo ?: "••••"}", color = Ink, style = MaterialTheme.typography.headlineMedium)
    Text("Jueces conectados ${t.judgeConnected}/${t.judgeCount}")
    Spacer(Modifier.height(8.dp))
    if (t.status == "BORRADOR") Button(onClick = vm::publish, colors = pinkBtn()) { Text("Publicar (abrir mesa)") }
    if (t.status == "INSCRIPCION") Button(onClick = vm::closeInscription, colors = goldBtn()) { Text("Cerrar inscripción y armar llave") }
    if (t.status == "INSCRIPCION_CERRADA") Button(onClick = vm::startTournament, colors = pinkBtn()) { Text("Arrancar torneo") }
    if (t.status == "EN_CURSO" || t.status == "INSCRIPCION_CERRADA") OutlinedButton(onClick = { vm.loadBracket(t.id) }) { Text("Ver llave") }
    OutlinedButton(onClick = vm::regenPin) { Text("Regenerar PIN") }
    if (t.status == "EN_CURSO") OutlinedButton(onClick = vm::closeTournament) { Text("Cerrar torneo") }
    TextButton(onClick = { vm.go(Dest.Home) }) { Text("Volver") }
    if (t.status == "BORRADOR") {
        Spacer(Modifier.height(8.dp))
        CardBox {
            Text("Configuración (borrador)", color = Ink)
            Text("Cambia lo que necesites antes de publicar. No es una plantilla fija.")
            var phase by remember { mutableStateOf(t.initialPhase) }
            var group by remember { mutableStateOf(t.filterGroupSize.toString()) }
            var adv by remember { mutableStateOf(t.filterAdvanceMode) }
            var pass by remember { mutableStateOf(t.filterPassCount.toString()) }
            var replicas by remember { mutableStateOf(t.replicaCount.toString()) }
            Select("Réplicas", replicas, listOf("1" to "1", "2" to "2", "3" to "3", "4" to "4")) { replicas = it }
            Select("Fase inicial", phase, listOf("FILTROS" to "Filtros", "OCTAVOS" to "Octavos", "CUARTOS" to "Cuartos", "SEMIS" to "Semis", "FINAL" to "Final")) { phase = it }
            if (phase == "FILTROS") {
                Select("MCs por grupo", group, listOf("2" to "2", "3" to "3", "4" to "4", "5" to "5", "6" to "6")) { group = it }
                Select("Avance de filtros", adv, listOf("PUNTAJE" to "Puntaje (ranking)", "DECISION_POR_FILTRO" to "Decisión por grupo")) { adv = it }
                if (adv == "DECISION_POR_FILTRO") {
                    Select("Pasan por grupo", pass, (1 until group.toInt()).map { it.toString() to it.toString() }) { pass = it }
                }
            }
            Button(
                onClick = {
                    vm.saveConfig(
                        PatchTournamentIn(
                            replicaCount = replicas.toInt(),
                            initialPhase = phase,
                            filterGroupSize = group.toInt(),
                            filterAdvanceMode = adv,
                            filterPassCount = pass.toInt().coerceAtMost(group.toInt() - 1),
                        ),
                    )
                },
                colors = goldBtn(),
            ) { Text("Guardar configuración") }
        }
    }
    if (t.status == "INSCRIPCION") {
        Spacer(Modifier.height(8.dp))
        CardBox {
            Text("Inscripción en mesa", color = Ink)
            Text("El cobro es fuera de la app. La foto es opcional.")
            var n by remember { mutableStateOf("") }
            var c by remember { mutableStateOf("") }
            var photo by remember { mutableStateOf<String?>(null) }
            val ctx = LocalContext.current
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                photo = ctx.contentResolver.openInputStream(uri)?.use { input ->
                    val bmp = BitmapFactory.decodeStream(input) ?: return@rememberLauncherForActivityResult
                    val scaled = Bitmap.createScaledBitmap(bmp, 480, (480f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 75, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }
            }
            OutlinedTextField(n, { n = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre artístico") })
            OutlinedTextField(c, { c = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Celular (opcional)") })
            OutlinedButton(onClick = { picker.launch("image/*") }) { Text(if (photo == null) "Foto opcional" else "Foto lista") }
            Button(onClick = { vm.addMc(n, c.ifBlank { null }, photo); n = ""; c = ""; photo = null }, colors = pinkBtn()) { Text("Inscribir") }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("Inscritos (${state.participants.size})", style = MaterialTheme.typography.titleLarge)
    state.participants.forEach { p ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.photoUrl != null) Pill("foto")
                Spacer(Modifier.padding(4.dp))
                Column { Text(p.artisticName); Text(p.contact ?: "sin celular", color = MaterialTheme.colorScheme.onBackground.copy(0.6f)) }
            }
            if (t.status == "INSCRIPCION") TextButton(onClick = { vm.removeMc(p.id) }) { Text("Quitar", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun Bracket(vm: TorneoViewModel, state: UiState) {
    val br = state.bracket ?: return
    Text("Llave · ${br.tournament.name}", style = MaterialTheme.typography.headlineLarge)
    Text("Solo organizador y jueces. PIN ${br.tournament.pinDemo ?: ""}")
    TextButton(onClick = { vm.openTournament(br.tournament.id) }) { Text("Ficha del torneo") }
    if (br.filterRanking.isNotEmpty() && br.tournament.filterAdvanceMode == "PUNTAJE") {
        CardBox {
            Text("Ranking de filtros", color = Ink)
            br.filterRanking.take(12).forEach { r ->
                Text("${r.rank}. ${r.artisticName}  ${r.total}" + if (r.advances) "  → pasa" else "")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    br.phases.forEach { ph ->
        Text(phaseEs(ph.type), color = Ink, style = MaterialTheme.typography.headlineMedium)
        br.battles.filter { it.phase.id == ph.id }.forEach { b ->
            val names = (if (b.mcs.isNotEmpty()) b.mcs else listOfNotNull(b.mcA, b.mcB)).joinToString(" · ") { it.artisticName }.ifBlank { "BYE" }
            CardBox {
                Text(if (b.isFilterGroup) "Grupo: $names" else names, style = MaterialTheme.typography.titleLarge)
                Text(b.battle.status)
                if (b.battle.passedIds.isNotEmpty()) Text("Pasan: ${b.battle.passedIds.size}", color = Ink)
                if (b.battle.winnerId != null && !b.isFilterGroup) {
                    val w = b.mcs.firstOrNull { it.id == b.battle.winnerId }?.artisticName
                        ?: if (b.battle.winnerId == b.mcA?.id) b.mcA?.artisticName else b.mcB?.artisticName
                    Text("Gana $w", color = Ink)
                }
                val ready = b.battle.status == "PENDIENTE" && b.mcs.size >= 2 && br.tournament.status == "EN_CURSO"
                if (ready) {
                    Button(onClick = { vm.openBattle(b.battle.id) }, colors = pinkBtn()) {
                        Text(if (b.isFilterGroup) "Abrir grupo" else "Abrir batalla")
                    }
                } else {
                    OutlinedButton(onClick = { vm.showBattle(b.battle.id) }) { Text("Ver") }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun BattleOrg(vm: TorneoViewModel, state: UiState) {
    val v = state.battle ?: return
    val b = v.battle
    Text(if (v.isFilterGroup) "Grupo de filtros" else phaseEs(v.phase.type), style = MaterialTheme.typography.headlineLarge)
    if (v.isFilterGroup) Text(filterAdvanceEs(v.filterAdvanceMode ?: "PUNTAJE"), color = Ink)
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
        if (v.filterAdvanceMode == "DECISION_POR_FILTRO") {
            if (v.needsOrganizerTiebreak) {
                Text("Empate. Elige quién pasa.")
                v.mcs.forEach { mc ->
                    Button(onClick = { vm.confirm(passIds = listOf(mc.id)) }, colors = goldBtn()) { Text("Pasa ${mc.artisticName}") }
                }
            } else if (v.suggestedPassIds.isNotEmpty()) {
                Button(onClick = { vm.confirm(passIds = v.suggestedPassIds) }, colors = pinkBtn()) { Text("Confirmar quién pasa") }
            }
        } else if (v.missingJudgeIds.isEmpty() && v.scores.isNotEmpty()) {
            Button(onClick = { vm.confirm() }, colors = pinkBtn()) { Text("Cerrar grupo (ranking al final)") }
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
    TextButton(onClick = { vm.loadBracket() }) { Text("Volver a la llave") }
}

@Composable
private fun JudgeGroups(vm: TorneoViewModel, state: UiState) {
    val t = state.tournament ?: state.me?.tournament
    val br = state.bracket
    Text("Grupos", style = MaterialTheme.typography.headlineLarge)
    if (t != null) Text(t.name, color = Muted)
    Spacer(Modifier.height(12.dp))
    val groups = br?.battles?.let { battles ->
        val filtros = battles.filter { it.isFilterGroup }
        if (filtros.isNotEmpty()) filtros else battles
    }.orEmpty()
    if (groups.isEmpty()) {
        Text("Todavía no hay grupos.", color = Muted)
    } else {
        groups.forEach { b ->
            val names = (if (b.mcs.isNotEmpty()) b.mcs else listOfNotNull(b.mcA, b.mcB))
                .joinToString(" · ") { it.artisticName }.ifBlank { "BYE" }
            val open = b.battle.status == "ABIERTA"
            CardBox(onClick = { vm.openJudgeGroup(b.battle.id) }) {
                Text(names, style = MaterialTheme.typography.titleLarge)
                Text(
                    when {
                        open -> "En juego"
                        b.battle.status == "CERRADA" -> "Cerrado"
                        b.battle.passedIds.isNotEmpty() -> "Pasan ${b.battle.passedIds.size}"
                        else -> statusEs(b.battle.status)
                    },
                    color = Muted,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Judge(vm: TorneoViewModel, state: UiState) {
    val t = state.me?.tournament
    val v = state.battle
    TextButton(onClick = vm::loadJudgeGroups) { Text("Grupos") }
    Text("Juez ${state.me?.judge?.alias ?: ""}", style = MaterialTheme.typography.headlineLarge)
    Text(t?.name ?: "", color = Muted)
    if (v == null) {
        Text("Este grupo no está abierto.", color = Muted)
        return
    }
    val last = v.battle.currentReplica >= v.replicaCount
    val already = v.scores.any { it.judgeId == state.me?.judge?.id && it.replicaN == v.battle.currentReplica }
    val names = (if (v.mcs.isNotEmpty()) v.mcs else listOfNotNull(v.mcA, v.mcB)).joinToString(" vs ") { it.artisticName }
    Text(names, style = MaterialTheme.typography.titleLarge)
    if (!v.isFilterGroup) Text("Réplica ${v.battle.currentReplica} / ${v.replicaCount}")
    Text("${v.clock?.remainingS ?: "—"}s", color = Ink, fontSize = 48.sp)
    if (already) {
        Text("Voto cerrado. Esperando al resto del panel.", color = Muted)
    } else if (v.isFilterGroup && v.filterAdvanceMode == "PUNTAJE") {
        val scores = remember(v.mcs) { v.mcs.associate { it.id to mutableStateOf("8") } }
        v.mcs.forEach { mc ->
            val st = scores[mc.id]!!
            OutlinedTextField(st.value, { st.value = it }, label = { Text("${mc.artisticName} 0–10") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        Button(onClick = { vm.voteFilterScores(scores.mapValues { it.value.value.toDoubleOrNull() ?: 0.0 }) }, colors = pinkBtn()) { Text("Cerrar puntaje") }
    } else if (v.isFilterGroup) {
        var picked by remember { mutableStateOf(setOf<String>()) }
        val n = (state.me?.tournament?.filterPassCount ?: 1)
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
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 28.dp),
    )
}

@Composable private fun primaryBtn() = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = androidx.compose.ui.graphics.Color.White)
@Composable private fun pinkBtn() = primaryBtn()
@Composable private fun goldBtn() = primaryBtn()
@Composable private fun mintBtn() = primaryBtn()
