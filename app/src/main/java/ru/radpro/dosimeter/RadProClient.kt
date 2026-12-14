package ru.radpro.dosimeter

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.SystemClock
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException

sealed interface LinkState {
    data object Disconnected : LinkState
    data object WaitingPermission : LinkState
    data object Connecting : LinkState
    data class Connected(val name: String) : LinkState
}

class RadProException(message: String) : Exception(message)

/**
 * Текстовый протокол RadPro: строка команды, оканчивающаяся '\n'; ответ "OK [значение]" или "ERROR ...".
 * Все команды проходят через одну очередь (Channel) и выполняются строго последовательно.
 */
class RadProClient(private val ctx: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "ru.radpro.dosimeter.USB_PERMISSION"
    }

    private class Request(
        val line: String,
        val timeoutMs: Long,
        val multiLine: Boolean,
        val result: CompletableDeferred<Result<String>> = CompletableDeferred(),
    )

    private val usb = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var port: UsbSerialPort? = null
    private var queue: Channel<Request>? = null
    private var worker: Job? = null

    private val _state = MutableStateFlow<LinkState>(LinkState.Disconnected)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    // ---------- поиск устройства и разрешение ----------

    fun findDevice(): UsbDevice? {
        UsbSerialProber.getDefaultProber().findAllDrivers(usb).firstOrNull()?.let { return it.device }
        // Запасной вариант: любое устройство с интерфейсом CDC (класс 2)
        return usb.deviceList.values.firstOrNull { d ->
            (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_COMM }
        }
    }

    fun hasPermission(device: UsbDevice): Boolean = usb.hasPermission(device)

    fun requestPermission(device: UsbDevice) {
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(ctx.packageName)
        val pi = PendingIntent.getBroadcast(
            ctx, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        _state.value = LinkState.WaitingPermission
        usb.requestPermission(device, pi)
    }

    fun markDisconnected() { _state.value = LinkState.Disconnected }

    // ---------- подключение ----------

    private fun driverFor(device: UsbDevice): UsbSerialDriver =
        UsbSerialProber.getDefaultProber().probeDevice(device) ?: CdcAcmSerialDriver(device)

    suspend fun connect(device: UsbDevice) = withContext(Dispatchers.IO) {
        disconnect()
        _state.value = LinkState.Connecting
        try {
            val conn = usb.openDevice(device) ?: throw RadProException("не удалось открыть USB-устройство")
            val p = driverFor(device).ports.firstOrNull() ?: throw RadProException("у устройства нет serial-порта")
            p.open(conn)
            p.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            runCatching { p.setDTR(true); p.setRTS(true) }
            port = p

            val ch = Channel<Request>(Channel.UNLIMITED)
            queue = ch
            worker = scope.launch {
                for (req in ch) {
                    val res = try {
                        Result.success(execute(p, req))
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    req.result.complete(res)
                    if (res.exceptionOrNull() is IOException) {
                        disconnect()
                        break
                    }
                }
            }
            val title = device.productName ?: "USB"
            _state.value = LinkState.Connected("%s (%04x:%04x)".format(title, device.vendorId, device.productId))
        } catch (e: Exception) {
            closePort()
            _state.value = LinkState.Disconnected
            throw e
        }
    }

    @Synchronized
    fun disconnect() {
        val ch = queue
        queue = null
        ch?.close()
        worker?.cancel()
        worker = null
        if (ch != null) {
            while (true) {
                val r = ch.tryReceive().getOrNull() ?: break
                r.result.complete(Result.failure(RadProException("соединение закрыто")))
            }
        }
        closePort()
        _state.value = LinkState.Disconnected
    }

    private fun closePort() {
        runCatching { port?.close() }
        port = null
    }

    fun close() {
        disconnect()
        scope.cancel()
    }

    // ---------- очередь команд ----------

    suspend fun send(line: String, timeoutMs: Long = 2000, multiLine: Boolean = false): Result<String> {
        val ch = queue ?: return Result.failure(RadProException("нет подключения"))
        val req = Request(line, timeoutMs, multiLine)
        if (ch.trySend(req).isFailure) return Result.failure(RadProException("нет подключения"))
        return withTimeoutOrNull(timeoutMs + 3000) { req.result.await() }
            ?: Result.failure(RadProException("таймаут ответа"))
    }

    suspend fun get(name: String): Result<String> = send("GET $name")

    suspend fun getDouble(name: String): Result<Double> = get(name).mapCatching {
        it.trim().split(' ', ',')[0].toDouble()
    }

    /** Блокирующее выполнение одной команды (вызывается только из единственного worker'а). */
    private fun execute(p: UsbSerialPort, req: Request): String {
        val buf = ByteArray(4096)
        // сбросить устаревшие данные во входном буфере
        while (p.read(buf, 20) > 0) { /* drain */ }

        p.write((req.line + "\n").toByteArray(Charsets.UTF_8), 1000)

        val out = ByteArrayOutputStream()
        val deadline = SystemClock.elapsedRealtime() + req.timeoutMs
        var lastData = SystemClock.elapsedRealtime()
        var gotLine = false

        while (true) {
            val now = SystemClock.elapsedRealtime()
            if (now > deadline) {
                if (gotLine) break
                throw RadProException("таймаут ответа")
            }
            val n = p.read(buf, 100)
            if (n > 0) {
                out.write(buf, 0, n)
                lastData = now
                if (!gotLine) gotLine = (0 until n).any { buf[it] == '\n'.code.toByte() }
            }
            if (gotLine) {
                if (!req.multiLine) break
                if (now - lastData > 800) break // для длинных ответов ждём паузу в потоке
            }
        }

        val text = out.toString(Charsets.UTF_8.name()).replace("\r", "")
        val first = text.substringBefore('\n').trim()
        return when {
            first == "OK" -> if (req.multiLine) text.substringAfter('\n', "").trim() else ""
            first.startsWith("OK ") -> {
                val v = first.removePrefix("OK ")
                if (req.multiLine) (v + "\n" + text.substringAfter('\n', "")).trim() else v.trim()
            }
            first.startsWith("ERROR") -> throw RadProException(first)
            else -> throw RadProException("неожиданный ответ: ${first.take(60)}")
        }
    }
}
