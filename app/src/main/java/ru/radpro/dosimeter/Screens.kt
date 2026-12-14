package ru.radpro.dosimeter

import android.content.res.Configuration
import androidx.activity.compose.LocalActivityResultRegistryOwner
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

@Composable
fun DosimeterApp(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val resultOwner = LocalActivityResultRegistryOwner.current

    val localizedContext = remember(s.language, baseConfig) {
        val newConfig = Configuration(baseConfig)
        newConfig.setLocale(Locale(s.language))
        baseContext.createConfigurationContext(newConfig)
    }

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalActivityResultRegistryOwner provides resultOwner!!
    ) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(Unit) {
            vm.messages.collect { snackbar.showSnackbar(it) }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    val items = listOf(
                        R.string.tab_monitor to Icons.Default.Home,
                        R.string.tab_log to Icons.Default.DateRange,
                        R.string.tab_settings to Icons.Default.Settings,
                    )
                    items.forEachIndexed { i, (labelRes, icon) ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Icon(icon, contentDescription = stringResource(labelRes)) },
                            label = { Text(stringResource(labelRes)) },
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
}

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
            Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (alarm) stringResource(R.string.alarm_over) else stringResource(R.string.current_background),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (alarm) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    usv?.let { fmtUsv(it) } ?: dash,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (alarm) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                Text(stringResource(R.string.unit_usv_h), style = MaterialTheme.typography.titleMedium)
                Text(
                    (live.cpm?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: dash) + " CPM",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                stringResource(R.string.accumulated_dose),
                live.dose?.let { fmtDose(it) } ?: dash,
                Modifier.weight(1f),
                sub = live.pulses?.let {
                    String.format(
                        Locale.getDefault(),
                        stringResource(R.string.by_count),
                        fmtDose(it / (s.coef * 60.0))
                    )
                },
            )
            StatCard(
                stringResource(R.string.pulses),
                live.pulses?.toString() ?: dash,
                Modifier.weight(1f),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                stringResource(R.string.battery),
                live.battery?.let { String.format(Locale.getDefault(), "%.2f В", it) } ?: dash,
                Modifier.weight(1f),
            )
        }

        SectionCard(stringResource(R.string.chart_usv_h)) {
            LineChart(hist, unit = stringResource(R.string.unit_usv_h))
        }
    }
}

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
            ) { Text(stringResource(R.string.download_log)) }

            OutlinedButton(
                onClick = {
                    val stamp = java.time.LocalDateTime.now()
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))
                    launcher.launch("gc01_datalog_$stamp.csv")
                },
                enabled = log.points.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.save_csv)) }
        }

        if (log.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.loading_log), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        log.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            log.rawPreview?.takeIf { p -> p.isNotBlank() }?.let { p ->
                Text(
                    stringResource(R.string.device_response_prefix) + p,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (log.points.isNotEmpty()) {
            val usvs = log.points.map { it.cpm / s.coef }
            SectionCard(stringResource(R.string.summary)) {
                Text(stringResource(R.string.records_count, log.points.size))
                Text(stringResource(R.string.period, fmtTime(log.points.first().ts), fmtTime(log.points.last().ts)))
                Text(
                    stringResource(
                        R.string.avg_max,
                        fmtUsv(usvs.average()),
                        fmtUsv(usvs.max())
                    )
                )
            }
            SectionCard(stringResource(R.string.chart_usv_h)) {
                LineChart(downsample(usvs.map { it.toFloat() }, 400), unit = stringResource(R.string.unit_usv_h))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(fmtTime(log.points.first().ts), style = MaterialTheme.typography.labelSmall)
                    Text(fmtTime(log.points.last().ts), style = MaterialTheme.typography.labelSmall)
                }
            }
            SectionCard(stringResource(R.string.last_records)) {
                log.points.takeLast(15).asReversed().forEach { p ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmtTime(p.ts), style = MaterialTheme.typography.bodySmall)
                        Text(
                            String.format(Locale.getDefault(), "%.0f CPM · %s", p.cpm, fmtUsv(p.cpm / s.coef)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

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
    val live by vm.live.collectAsStateWithLifecycle()
    val connected = link is LinkState.Connected
    var confirm by remember { mutableStateOf<ResetKind?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard(stringResource(R.string.language)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = s.language == "ru",
                    onClick = { vm.updateSettings { it.copy(language = "ru") } },
                    label = { Text(stringResource(R.string.lang_ru)) },
                )
                FilterChip(
                    selected = s.language == "en",
                    onClick = { vm.updateSettings { it.copy(language = "en") } },
                    label = { Text(stringResource(R.string.lang_en)) },
                )
            }
        }

        SectionCard(stringResource(R.string.connection)) {
            StatusRow(link, onConnect = { vm.tryConnect() }, onDisconnect = { vm.disconnect() })
        }

        SectionCard(stringResource(R.string.device)) {
            Button(
                onClick = { vm.syncTime() },
                enabled = connected,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.sync_time)) }
            Text(
                stringResource(R.string.sync_time_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(stringResource(R.string.dose_calculation)) {
            NumberField(
                stringResource(R.string.sensitivity_label),
                s.coef,
            ) { v -> vm.updateSettings { it.copy(coef = v) } }
            Text(stringResource(R.string.poll_period), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 5).forEach { sec ->
                    FilterChip(
                        selected = s.pollSec == sec,
                        onClick = { vm.updateSettings { it.copy(pollSec = sec) } },
                        label = { Text(stringResource(R.string.seconds_short, sec)) },
                    )
                }
            }
        }

        SectionCard(stringResource(R.string.alarm)) {
            SwitchRow(stringResource(R.string.alarm_enable), s.alarmEnabled) { v ->
                vm.updateSettings { it.copy(alarmEnabled = v) }
            }
            NumberField(
                stringResource(R.string.threshold_label),
                s.threshold,
            ) { v -> vm.updateSettings { it.copy(threshold = v) } }
            SwitchRow(stringResource(R.string.vibration), s.vibrate) { v ->
                vm.updateSettings { it.copy(vibrate = v) }
            }
            SwitchRow(stringResource(R.string.sound), s.sound) { v ->
                vm.updateSettings { it.copy(sound = v) }
            }
            OutlinedButton(
                onClick = { vm.testAlarm() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.test_signal)) }
        }

        SectionCard(stringResource(R.string.reset_statistics)) {
            val danger = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            )
            OutlinedButton(
                onClick = { confirm = ResetKind.DOSE },
                enabled = connected,
                colors = danger,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.reset_dose)) }
            OutlinedButton(
                onClick = { confirm = ResetKind.DATALOG },
                enabled = connected,
                colors = danger,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.clear_log)) }
        }

        SectionCard(stringResource(R.string.about_device)) {
            if (live.deviceId.isNullOrBlank()) {
                Text(stringResource(R.string.device_not_connected))
            } else {
                val parts = live.deviceId!!.split(';').map { it.trim() }
                DeviceInfoRow(stringResource(R.string.hardware_model), parts.getOrNull(0))
                DeviceInfoRow(stringResource(R.string.firmware_version), parts.getOrNull(1))
                DeviceInfoRow(stringResource(R.string.serial_number), parts.getOrNull(2))
            }
            live.doseRaw?.let { raw ->
                Text(
                    stringResource(R.string.raw_dose_response) + raw,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    confirm?.let { kind ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(kind.titleRes)) },
            text = { Text(stringResource(kind.textRes)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.reset(kind)
                    confirm = null
                }) {
                    Text(stringResource(R.string.reset_button), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun DeviceInfoRow(label: String, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "—", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}
