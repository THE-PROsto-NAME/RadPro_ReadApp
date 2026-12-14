package ru.radpro.dosimeter

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

@Composable
fun DosimeterApp(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                val items = listOf(
                    "Монитор" to Icons.Default.Home,
                    "Журнал" to Icons.Default.DateRange,
                    "Настройки" to Icons.Default.Settings,
                )
                items.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> MonitorScreen(vm)
                1 -> LogScreen(vm)
                else -> SettingsScreen(vm)
            }
        }
    }
}

// ================= Монитор =================

@Composable
fun MonitorScreen(vm: MainViewModel) {
    val link by vm.link.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val hist by vm.history.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val alarm by vm.alarmActive.collectAsStateWithLifecycle()

    val usv = live.cpm?.let { it / s.coef }
    val dash = "—"

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatusRow(link, onConnect = { vm.tryConnect() }, onDisconnect = { vm.disconnect() })

        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (alarm) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.surfaceVariant
            ),
        ) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (alarm) "ПРЕВЫШЕН ПОРОГ" else "Текущий фон",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (alarm) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    usv?.let { fmtUsv(it) } ?: dash,
                    fontSize = 72.sp, fontWeight = FontWeight.Bold,
                    color = if (alarm) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                Text("мкЗв/ч", style = MaterialTheme.typography.titleMedium)
                Text(
                    (live.cpm?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: dash) + " CPM",
                    fontSize = 28.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                "Накопленная доза",
                live.dose?.let { fmtDose(it) } ?: dash,
                Modifier.weight(1f),
                sub = live.pulses?.let { String.format(Locale.getDefault(), "по счёту: %s", fmtDose(it / (s.coef * 60.0))) },
            )
            StatCard(
                "Импульсы",
                live.pulses?.toString() ?: dash,
                Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                "Батарея",
                live.battery?.let { String.format(Locale.getDefault(), "%.2f В", it) } ?: dash,
                Modifier.weight(1f),
            )
            StatCard("Прибор", live.deviceId ?: dash, Modifier.weight(1f))
        }

        SectionCard("График, мкЗв/ч") {
            LineChart(hist, unit = "мкЗв/ч")
        }
    }
}

// ================= Журнал =================

@Composable
fun LogScreen(vm: MainViewModel) {
    val link by vm.link.collectAsStateWithLifecycle()
    val log by vm.log.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportCsv(uri)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { vm.downloadDatalog() },
                enabled = link is LinkState.Connected && !log.loading,
                modifier = Modifier.weight(1f),
            ) { Text("Скачать журнал") }
            OutlinedButton(
                onClick = {
                    val stamp = java.time.LocalDateTime.now()
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))
                    launcher.launch("gc01_datalog_$stamp.csv")
                },
                enabled = log.points.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { Text("Сохранить CSV") }
        }

        if (log.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Загрузка журнала… это может занять время", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        log.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            log.rawPreview?.takeIf { p -> p.isNotBlank() }?.let { p ->
                Text(
                    "Ответ прибора (начало): $p",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (log.points.isNotEmpty()) {
            val usvs = log.points.map { it.cpm / s.coef }
            SectionCard("Сводка") {
                Text("Записей: ${log.points.size}")
                Text("Период: ${fmtTime(log.points.first().ts)} — ${fmtTime(log.points.last().ts)}")
                Text(
                    "Среднее: ${fmtUsv(usvs.average())} мкЗв/ч, максимум: ${fmtUsv(usvs.max())} мкЗв/ч"
                )
            }
            SectionCard("График, мкЗв/ч") {
                LineChart(downsample(usvs.map { it.toFloat() }, 400), unit = "мкЗв/ч")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(fmtTime(log.points.first().ts), style = MaterialTheme.typography.labelSmall)
                    Text(fmtTime(log.points.last().ts), style = MaterialTheme.typography.labelSmall)
                }
            }
            SectionCard("Последние записи") {
                log.points.takeLast(15).asReversed().forEach { p ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmtTime(p.ts), style = MaterialTheme.typography.bodySmall)
                        Text(
                            String.format(Locale.getDefault(), "%.0f CPM  ·  %s", p.cpm, fmtUsv(p.cpm / s.coef)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

// ================= Настройки =================

@Composable
private fun NumberField(label: String, initial: Double, onValid: (Double) -> Unit) {
    var text by remember { mutableStateOf(initial.toString().removeSuffix(".0")) }
    val parsed = text.replace(',', '.').toDoubleOrNull()
    OutlinedTextField(
        value = text,
        onValueChange = { new ->
            text = new
            new.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let(onValid)
        },
        label = { Text(label) },
        isError = parsed == null || parsed <= 0,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val link by vm.link.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val connected = link is LinkState.Connected
    var confirm by remember { mutableStateOf<ResetKind?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard("Подключение") {
            StatusRow(link, onConnect = { vm.tryConnect() }, onDisconnect = { vm.disconnect() })
        }

        SectionCard("Прибор") {
            Button(
                onClick = { vm.syncTime() },
                enabled = connected,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Синхронизировать часы") }
            Text(
                "Команда SET deviceTime установит время телефона (Unix, UTC).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard("Расчёт дозы") {
            NumberField("Чувствительность, CPM на 1 мкЗв/ч (M4011: 152.52)", s.coef) { v ->
                vm.updateSettings { it.copy(coef = v) }
            }
            Text("Период опроса", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 5).forEach { sec ->
                    FilterChip(
                        selected = s.pollSec == sec,
                        onClick = { vm.updateSettings { it.copy(pollSec = sec) } },
                        label = { Text("$sec с") },
                    )
                }
            }
        }

        SectionCard("Тревога") {
            SwitchRow("Включить тревогу", s.alarmEnabled) { v -> vm.updateSettings { it.copy(alarmEnabled = v) } }
            NumberField("Порог, мкЗв/ч", s.threshold) { v -> vm.updateSettings { it.copy(threshold = v) } }
            SwitchRow("Вибрация", s.vibrate) { v -> vm.updateSettings { it.copy(vibrate = v) } }
            SwitchRow("Звук", s.sound) { v -> vm.updateSettings { it.copy(sound = v) } }
            OutlinedButton(onClick = { vm.testAlarm() }, modifier = Modifier.fillMaxWidth()) {
                Text("Проверить сигнал")
            }
        }

        SectionCard("Сброс статистики") {
            val danger = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            OutlinedButton(
                onClick = { confirm = ResetKind.DOSE }, enabled = connected,
                colors = danger, modifier = Modifier.fillMaxWidth(),
            ) { Text("Сбросить накопленную дозу") }
            OutlinedButton(
                onClick = { confirm = ResetKind.DATALOG }, enabled = connected,
                colors = danger, modifier = Modifier.fillMaxWidth(),
            ) { Text("Очистить журнал прибора") }
        }
    }

    confirm?.let { kind ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(kind.title) },
            text = { Text(kind.text) },
            confirmButton = {
                TextButton(onClick = { vm.reset(kind); confirm = null }) {
                    Text("Сбросить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Отмена") } },
        )
    }
}
