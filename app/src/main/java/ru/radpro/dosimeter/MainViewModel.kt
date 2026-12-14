package ru.radpro.dosimeter

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Live(
    val cpm: Double? = null,
    val dose: Double? = null,
    val doseRaw: String? = null,
    val pulses: Long? = null,
    val battery: Double? = null,
    val deviceId: String? = null,
)

data class LogState(
    val loading: Boolean = false,
    val points: List<LogPoint> = emptyList(),
    val error: String? = null,
    val rawPreview: String? = null,
)

enum class ResetKind(
    val command: String,
    val titleRes: Int,
    val textRes: Int,
    val doneRes: Int,
) {
    DOSE(
        "RESET tubeDose",
        R.string.reset_dose_title,
        R.string.reset_dose_text,
        R.string.reset_dose_done,
    ),
    DATALOG(
        "RESET datalog",
        R.string.clear_log_title,
        R.string.clear_log_text,
        R.string.clear_log_done,
    ),
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx: Context = app.applicationContext
    val client = RadProClient(ctx)
    private val store = SettingsStore(ctx)
    private val alarm = AlarmNotifier(ctx)

    val settings: StateFlow<AppSettings> = store.flow
    val link: StateFlow<LinkState> = client.state

    private val _live = MutableStateFlow(Live())
    val live: StateFlow<Live> = _live.asStateFlow()

    private val _history = MutableStateFlow<List<Float>>(emptyList())
    val history: StateFlow<List<Float>> = _history.asStateFlow()

    private val _alarmActive = MutableStateFlow(false)
    val alarmActive: StateFlow<Boolean> = _alarmActive.asStateFlow()

    private val _log = MutableStateFlow(LogState())
    val log: StateFlow<LogState> = _log.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    @Volatile private var logBusy = false
    @Volatile private var connecting = false
    private var pollJob: Job? = null
    private var lastAlarm = 0L

    private val permReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            val dev = IntentCompat.getParcelableExtra(i, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            if (granted && dev != null) {
                connect(dev)
            } else {
                client.markDisconnected()
                say(ctx.getString(R.string.usb_permission_denied))
            }
        }
    }

    private val attachReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> tryConnect(silent = true)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (client.state.value !is LinkState.Disconnected) {
                        client.disconnect()
                        say(ctx.getString(R.string.cable_disconnected))
                    }
                }
            }
        }
    }

    init {
        ContextCompat.registerReceiver(
            ctx, permReceiver,
            IntentFilter(RadProClient.ACTION_USB_PERMISSION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            ctx, attachReceiver,
            IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            },
            ContextCompat.RECEIVER_EXPORTED
        )
        viewModelScope.launch {
            client.state.collect { st ->
                if (st is LinkState.Connected) startPolling()
                else {
                    pollJob?.cancel()
                    _alarmActive.value = false
                }
            }
        }
    }

    private fun say(text: String) { _messages.tryEmit(text) }

    fun tryConnect(silent: Boolean = false) {
        if (connecting || client.state.value !is LinkState.Disconnected) return
        val dev = client.findDevice()
        if (dev == null) {
            if (!silent) say(ctx.getString(R.string.device_not_found))
            return
        }
        if (client.hasPermission(dev)) connect(dev) else client.requestPermission(dev)
    }

    private fun connect(dev: UsbDevice) {
        if (connecting) return
        connecting = true
        viewModelScope.launch {
            try {
                client.connect(dev)
            } catch (e: Exception) {
                say(ctx.getString(R.string.error_connect) + ": " + e.message)
            } finally {
                connecting = false
            }
        }
    }

    fun disconnect() = client.disconnect()

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            _live.value = Live()
            _history.value = emptyList()
            client.get("deviceId")
                .onSuccess { id -> _live.update { it.copy(deviceId = id) } }
                .onFailure { say(ctx.getString(R.string.device_not_responding) + ": " + it.message) }

            var tick = 0
            while (isActive && client.state.value is LinkState.Connected) {
                if (!logBusy) {
                    client.getDouble("tubeRate").onSuccess { onRate(it) }

                    client.getDoseRaw().onSuccess { raw ->
                        val doseUsv = parseDoseToUsv(raw, settings.value.coef)
                        _live.update { it.copy(dose = doseUsv, doseRaw = raw) }
                    }.onFailure { e ->
                        _live.update { it.copy(dose = null, doseRaw = "ERROR: ${e.message}") }
                    }

                    client.getDouble("tubePulseCount").onSuccess { n ->
                        _live.update { it.copy(pulses = n.toLong()) }
                    }
                    if (tick % 10 == 0) {
                        client.getDouble("deviceBatteryVoltage").onSuccess { v ->
                            _live.update { it.copy(battery = v) }
                        }
                    }
                    tick++
                }
                delay(settings.value.pollSec * 1000L)
            }
        }
    }

    private fun parseDoseToUsv(raw: String, coef: Double): Double? {
        val num = raw.trim()
            .substringBefore(' ')
            .replace(',', '.')
            .toDoubleOrNull() ?: return null
        return if (num > 5000.0) num / (coef * 60.0) else num
    }

    private fun onRate(cpm: Double) {
        val s = settings.value
        val usv = cpm / s.coef
        _live.update { it.copy(cpm = cpm) }
        _history.update { (it + usv.toFloat()).takeLast(300) }
        val over = s.alarmEnabled && usv >= s.threshold
        _alarmActive.value = over
        val now = SystemClock.elapsedRealtime()
        if (over && now - lastAlarm > 4000) {
            lastAlarm = now
            alarm.fire(s.vibrate, s.sound)
        }
    }

    fun downloadDatalog() {
        if (_log.value.loading) return
        viewModelScope.launch {
            logBusy = true
            _log.value = LogState(loading = true)
            try {
                val res = client.send("GET datalog", timeoutMs = 120_000, multiLine = true)
                _log.value = res.fold(
                    onSuccess = { raw ->
                        val pts = withContext(Dispatchers.Default) { DatalogParser.parse(raw) }
                        if (pts.isEmpty())
                            LogState(
                                error = ctx.getString(R.string.log_empty),
                                rawPreview = raw.take(300)
                            )
                        else
                            LogState(points = pts, rawPreview = raw.take(300))
                    },
                    onFailure = {
                        LogState(error = ctx.getString(R.string.error_generic) + ": " + it.message)
                    }
                )
            } finally {
                logBusy = false
            }
        }
    }

    fun exportCsv(uri: Uri) {
        val pts = _log.value.points
        val coef = settings.value.coef
        viewModelScope.launch(Dispatchers.IO) {
            val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(ZoneId.systemDefault())
            runCatching {
                ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { w ->
                    w.write("unix_time,local_time,cpm,usv_h\n")
                    for (p in pts) {
                        w.write(
                            String.format(
                                Locale.US, "%d,%s,%.2f,%.4f\n",
                                p.ts,
                                fmt.format(Instant.ofEpochSecond(p.ts)),
                                p.cpm,
                                p.cpm / coef
                            )
                        )
                    }
                }
            }.onSuccess {
                say(ctx.getString(R.string.saved_records, pts.size))
            }.onFailure {
                say(ctx.getString(R.string.save_file_error) + ": " + it.message)
            }
        }
    }

    fun syncTime() {
        viewModelScope.launch {
            val ts = System.currentTimeMillis() / 1000
            client.send("SET deviceTime $ts")
                .onSuccess { say(ctx.getString(R.string.time_synced)) }
                .onFailure { say(ctx.getString(R.string.sync_error) + ": " + it.message) }
        }
    }

    fun reset(kind: ResetKind) {
        viewModelScope.launch {
            client.send(kind.command)
                .onSuccess {
                    if (kind == ResetKind.DATALOG) _log.value = LogState()
                    say(ctx.getString(kind.doneRes))
                }
                .onFailure { say(ctx.getString(R.string.error_generic) + ": " + it.message) }
        }
    }

    fun updateSettings(block: (AppSettings) -> AppSettings) = store.update(block)

    fun testAlarm() {
        val s = settings.value
        alarm.fire(s.vibrate, s.sound)
    }

    override fun onCleared() {
        runCatching { ctx.unregisterReceiver(permReceiver) }
        runCatching { ctx.unregisterReceiver(attachReceiver) }
        client.close()
        alarm.release()
    }
}