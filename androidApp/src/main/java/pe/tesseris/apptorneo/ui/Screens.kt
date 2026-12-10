package pe.tesseris.apptorneo.ui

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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.tesseris.apptorneo.data.CreateTournamentIn
import pe.tesseris.apptorneo.data.modeEs
import pe.tesseris.apptorneo.data.phaseEs
import pe.tesseris.apptorneo.data.statusEs

@Composable
fun AppScreen(vm: TorneoViewModel, state: UiState) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("TORNEO FREESTYLE", color = Pink, style = MaterialTheme.typography.titleLarge)
            if (state.me != null) TextButton(onClick = vm::logout) { Text("Salir", color = Gold) }
        }
        if (state.loading) {
            CircularProgressIndicator(color = Pink, modifier = Modifier.align(Alignment.CenterHorizontally).padding(8.dp))
        }
        state.error?.let { Banner(it, true) { vm.clearMessage() } }
        state.notice?.let { Banner(it, false) { vm.clearMessage() } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (state.dest) {
                Dest.Welcome -> Welcome(vm, state)
                Dest.Home -> Home(vm, state)
                Dest.Create -> Create(vm)
                Dest.Detail -> Detail(vm, state)
                Dest.Bracket -> Bracket(vm, state)
                Dest.Battle -> BattleOrg(vm, state)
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
private fun Welcome(vm: TorneoViewModel, state: UiState) {
    var orgName by remember { mutableStateOf("") }
    var orgPhone by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf(state.demoOtp.orEmpty()) }
    var jPhone by remember { mutableStateOf("") }
    var jPin by remember { mutableStateOf("") }
    var jAlias by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(state.baseUrl) }
    Text("La mesa manda.", style = MaterialTheme.typography.headlineLarge)
    Text("Cualquier organizador crea el torneo. Los jueces entran con el celular del organizador y el PIN.", color = MaterialTheme.colorScheme.onBackground.copy(0.7f))
    Spacer(Modifier.height(12.dp))
    CardBox {
        Text("Servidor (nube demo)", color = Gold)
        OutlinedTextField(url, { url = it }, modifier = Modifier.fillMaxWidth(), label = { Text("URL") })
        Button(onClick = { vm.setBaseUrl(url) }, colors = pinkBtn()) { Text("Usar este servidor") }
    }
    Spacer(Modifier.height(12.dp))
    CardBox {
        Text("Soy organizador", style = MaterialTheme.typography.headlineMedium, color = Gold)
        OutlinedTextField(orgName, { orgName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Tu nombre") })
        OutlinedTextField(orgPhone, { orgPhone = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Celular") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        Button(onClick = { vm.requestOtp(orgPhone, orgName) }, colors = pinkBtn(), modifier = Modifier.fillMaxWidth()) { Text("Pedir código") }
        OutlinedTextField(otp, { otp = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Código (demo, no hay SMS)") })
        Button(onClick = { vm.verifyOtp(orgPhone, otp.ifBlank { state.demoOtp.orEmpty() }) }, colors = goldBtn(), modifier = Modifier.fillMaxWidth()) { Text("Entrar") }
    }
    Spacer(Modifier.height(12.dp))
    CardBox {
        Text("Soy juez", style = MaterialTheme.typography.headlineMedium, color = Mint)
        OutlinedTextField(jPhone, { jPhone = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Celular del organizador") })
        OutlinedTextField(jPin, { jPin = it }, modifier = Modifier.fillMaxWidth(), label = { Text("PIN del torneo") })
        OutlinedTextField(jAlias, { jAlias = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Tu alias en mesa") })
        Button(onClick = { vm.joinJudge(jPhone, jPin, jAlias) }, colors = mintBtn(), modifier = Modifier.fillMaxWidth()) { Text("Unirme al torneo") }
    }
}

@Composable
private fun Home(vm: TorneoViewModel, state: UiState) {
    Text("Tus torneos", style = MaterialTheme.typography.headlineLarge)
    Text("Hola ${state.me?.organizer?.name ?: ""}")
    Row {
        Button(onClick = { vm.go(Dest.Create) }, colors = pinkBtn()) { Text("Crear torneo") }
        Spacer(Modifier.padding(6.dp))
        Button(onClick = vm::seedDemo, colors = goldBtn()) { Text("Ejemplo Callao") }
    }
    Spacer(Modifier.height(12.dp))
    state.tournaments.forEach { t ->
        CardBox(onClick = { vm.openTournament(t.id) }) {
            Text(t.name, style = MaterialTheme.typography.titleLarge)
            Text("${statusEs(t.status)} · ${t.venue}")
            Text("PIN ${t.pinDemo ?: "••••"} · jueces ${t.judgeConnected}/${t.judgeCount}", color = Gold)
        }
        Spacer(Modifier.height(8.dp))
    }
    if (state.tournaments.isEmpty()) Text("Todavía no tienes torneos.")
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
    var phase by remember { mutableStateOf("CUARTOS") }
    var size by remember { mutableStateOf("8") }
    var pin by remember { mutableStateOf("") }
    Text("Nuevo torneo", style = MaterialTheme.typography.headlineLarge)
    OutlinedTextField(name, { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre") })
    OutlinedTextField(venue, { venue = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Sede") })
    OutlinedTextField(date, { date = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Fecha (YYYY-MM-DD)") })
    Select("Modo de puntaje", mode, listOf("GANADOR_DIRECTO" to "Elegir ganador(es)", "NUMERICO" to "Números 0–10")) { mode = it }
    Select("Réplicas", replicas, listOf("2" to "2", "3" to "3", "4" to "4")) { replicas = it }
    Select("Jueces", judges, listOf("1" to "1", "3" to "3", "5" to "5")) { judges = it }
    Select("Fase inicial", phase, listOf("FILTROS" to "Filtros", "OCTAVOS" to "Octavos", "CUARTOS" to "Cuartos", "SEMIS" to "Semis", "FINAL" to "Final")) { phase = it }
    Select("Tamaño de llave", size, listOf("8" to "8", "16" to "16", "32" to "32")) { size = it }
    OutlinedTextField(pin, { pin = it }, modifier = Modifier.fillMaxWidth(), label = { Text("PIN (opcional)") })
    Button(
        onClick = {
            vm.create(
                CreateTournamentIn(name, venue, date, mode, replicas.toInt(), judges.toInt(), phase, size.toInt(), pin.ifBlank { null }),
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
    }
    Text("${t.venue} · ${t.dateIso}")
    Text("Celular jueces: ${t.organizerPhone}")
    Text("PIN: ${t.pinDemo ?: "••••"}", color = Gold, style = MaterialTheme.typography.headlineMedium)
    Text("Jueces conectados ${t.judgeConnected}/${t.judgeCount}")
    Spacer(Modifier.height(8.dp))
    if (t.status == "BORRADOR") Button(onClick = vm::publish, colors = pinkBtn()) { Text("Publicar (abrir mesa)") }
    if (t.status == "INSCRIPCION") Button(onClick = vm::closeInscription, colors = goldBtn()) { Text("Cerrar inscripción y armar llave") }
    if (t.status == "INSCRIPCION_CERRADA") Button(onClick = vm::startTournament, colors = pinkBtn()) { Text("Arrancar torneo") }
    if (t.status == "EN_CURSO" || t.status == "INSCRIPCION_CERRADA") OutlinedButton(onClick = { vm.loadBracket(t.id) }) { Text("Ver llave") }
    OutlinedButton(onClick = vm::regenPin) { Text("Regenerar PIN") }
    if (t.status == "EN_CURSO") OutlinedButton(onClick = vm::closeTournament) { Text("Cerrar torneo") }
    TextButton(onClick = { vm.go(Dest.Home) }) { Text("Volver") }
    if (t.status == "INSCRIPCION") {
        Spacer(Modifier.height(8.dp))
        CardBox {
            Text("Inscripción en mesa", color = Gold)
            Text("El cobro es fuera de la app.")
            var n by remember { mutableStateOf("") }
            var c by remember { mutableStateOf("") }
            OutlinedTextField(n, { n = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre artístico") })
            OutlinedTextField(c, { c = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Celular (opcional)") })
            Button(onClick = { vm.addMc(n, c.ifBlank { null }); n = ""; c = "" }, colors = pinkBtn()) { Text("Inscribir") }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("Inscritos (${state.participants.size})", style = MaterialTheme.typography.titleLarge)
    state.participants.forEach { p ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text(p.artisticName); Text(p.contact ?: "sin celular", color = MaterialTheme.colorScheme.onBackground.copy(0.6f)) }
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
    br.phases.forEach { ph ->
        Text(phaseEs(ph.type), color = Gold, style = MaterialTheme.typography.headlineMedium)
        br.battles.filter { it.phase.id == ph.id }.forEach { b ->
            val a = b.mcA?.artisticName ?: "BYE"
            val bn = b.mcB?.artisticName ?: "BYE"
            CardBox {
                Text("$a  vs  $bn", style = MaterialTheme.typography.titleLarge)
                Text(b.battle.status)
                if (b.battle.winnerId != null) {
                    val w = if (b.battle.winnerId == b.mcA?.id) a else bn
                    Text("Gana $w", color = Gold)
                }
                if (b.battle.status == "PENDIENTE" && b.mcA != null && b.mcB != null && br.tournament.status == "EN_CURSO") {
                    Button(onClick = { vm.openBattle(b.battle.id) }, colors = pinkBtn()) { Text("Abrir batalla") }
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
    Text(phaseEs(v.phase.type), style = MaterialTheme.typography.headlineLarge)
    Text("${v.clock?.remainingS ?: 60}s", color = Pink, fontSize = 56.sp)
    Text("Réplica ${b.currentReplica} de ${v.replicaCount} · faltan ${v.missingJudgeIds.size} votos")
    Row {
        Button(onClick = { vm.clock(true) }, colors = pinkBtn()) { Text("Reloj") }
        Spacer(Modifier.padding(6.dp))
        OutlinedButton(onClick = { vm.clock(false) }) { Text("Pausa") }
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(v.mcA?.artisticName ?: "—", style = MaterialTheme.typography.titleLarge)
            Text("${b.replicaWinsA}", color = Gold, fontSize = 32.sp)
        }
        Text("VS")
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(v.mcB?.artisticName ?: "—", style = MaterialTheme.typography.titleLarge)
            Text("${b.replicaWinsB}", color = Gold, fontSize = 32.sp)
        }
    }
    if (v.needsOrganizerTiebreak) {
        Text("Empate. Elige ganador (desempate del organizador).")
        Button(onClick = { vm.confirm(v.mcA?.id) }, colors = goldBtn()) { Text("Gana ${v.mcA?.artisticName}") }
        Button(onClick = { vm.confirm(v.mcB?.id) }, colors = goldBtn()) { Text("Gana ${v.mcB?.artisticName}") }
    } else if (v.suggestedWinnerId != null) {
        Button(onClick = { vm.confirm() }, colors = pinkBtn()) { Text("Confirmar ganador") }
    }
    var reason by remember { mutableStateOf("Error de mesa") }
    OutlinedTextField(reason, { reason = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Motivo si anulas") })
    OutlinedButton(onClick = { vm.annul(reason) }) { Text("Anular batalla") }
    TextButton(onClick = { vm.loadBracket() }) { Text("Volver a la llave") }
}

@Composable
private fun Judge(vm: TorneoViewModel, state: UiState) {
    val t = state.me?.tournament
    val v = state.battle
    Text("Juez ${state.me?.judge?.alias ?: ""}", style = MaterialTheme.typography.headlineLarge)
    Text(t?.name ?: "", color = Gold)
    if (v == null) {
        Text("Esperando que el organizador abra la batalla.")
        Button(onClick = vm::refreshLive, colors = mintBtn()) { Text("Actualizar") }
        return
    }
    val last = v.battle.currentReplica >= v.replicaCount
    val already = v.scores.any { it.judgeId == state.me?.judge?.id && it.replicaN == v.battle.currentReplica }
    Text("${v.mcA?.artisticName} vs ${v.mcB?.artisticName}", style = MaterialTheme.typography.titleLarge)
    Text("Réplica ${v.battle.currentReplica} / ${v.replicaCount}")
    Text("${v.clock?.remainingS ?: "—"}s", color = Pink, fontSize = 48.sp)
    if (already) {
        Text("Voto cerrado. Esperando al resto del panel.", color = Mint)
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
        color = Gold,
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

@Composable private fun pinkBtn() = ButtonDefaults.buttonColors(containerColor = Pink, contentColor = androidx.compose.ui.graphics.Color.White)
@Composable private fun goldBtn() = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = androidx.compose.ui.graphics.Color(0xFF1A1200))
@Composable private fun mintBtn() = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = androidx.compose.ui.graphics.Color(0xFF04221C))
