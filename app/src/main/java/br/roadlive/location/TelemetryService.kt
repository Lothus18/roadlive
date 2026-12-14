package br.roadlive.location

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.IBinder
import androidx.core.app.NotificationCompat
import br.roadlive.diagnostics.AppLog
import com.google.android.gms.location.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File

/**
 * Serviço em primeiro plano que lê o GNSS REAL (FusedLocationProviderClient, 1 Hz, alta precisão),
 * resolve rua/bairro/cidade e publica [TelemetrySample] em [TelemetryBus].
 *
 * Se não houver fix por > 5 s → publica hasFix=false (UI mostra "Sinal GPS Fraco/Perdido").
 * Em modo viagem offline grava 1 linha JSON por segundo em /files/trips/<id>.jsonl.
 */
class TelemetryService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var fused: FusedLocationProviderClient
    private lateinit var geocoder: ReverseGeocoder
    private var tripWriter: java.io.BufferedWriter? = null
    private var lastFixAt = 0L
    private var lastLocation: Location? = null
    private var lastAddress: Address? = null

    private val callback = object : LocationCallback() {
        override fun onLocationResult(r: LocationResult) {
            val loc = r.lastLocation ?: return
            lastFixAt = System.currentTimeMillis()
            lastLocation = loc
            scope.launch {
                lastAddress = geocoder.resolve(loc) ?: lastAddress
            }
        }
        override fun onLocationAvailability(a: LocationAvailability) {
            if (!a.isLocationAvailable) AppLog.w("GPS", "Localização indisponível")
        }
    }

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
        geocoder = ReverseGeocoder(this, OkHttpClient()) // em produção injete o cliente da rede celular
        startForeground(1, buildNotification())
        requestUpdates()
        startTicker()
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .setWaitForAccurateLocation(false)
            .build()
        fused.requestLocationUpdates(req, callback, mainLooper)
    }

    /** Emite uma amostra por segundo, sempre refletindo o estado real do GPS. */
    private fun startTicker() = scope.launch {
        while (isActive) {
            val now = System.currentTimeMillis()
            val loc = lastLocation
            val fresh = loc != null && now - lastFixAt < 5000
            val sample = if (fresh && loc != null) TelemetrySample(
                timestamp = now,
                lat = loc.latitude, lon = loc.longitude,
                altitude = if (loc.hasAltitude()) loc.altitude else 0.0,
                bearing = if (loc.hasBearing()) loc.bearing else 0f,
                speedKmh = if (loc.hasSpeed()) loc.speed * 3.6f else 0f,
                accuracyM = loc.accuracy,
                street = lastAddress?.street.orEmpty(),
                district = lastAddress?.district.orEmpty(),
                city = lastAddress?.city.orEmpty(),
                hasFix = true,
                pixEvents = TelemetryBus.drainPix(),
            ) else TelemetrySample(timestamp = now, hasFix = false, pixEvents = TelemetryBus.drainPix())

            TelemetryBus.publish(sample)
            tripWriter?.let { w ->
                // Só grava quando há fix real; nunca preenche lacunas.
                if (sample.hasFix || sample.pixEvents.isNotEmpty()) {
                    w.write(Json.encodeToString(sample)); w.newLine(); w.flush()
                }
            }
            delay(1000)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_TRIP -> {
                val dir = File(filesDir, "trips").apply { mkdirs() }
                val f = File(dir, "trip_${System.currentTimeMillis()}.jsonl")
                tripWriter = f.bufferedWriter()
                AppLog.i("TRIP", "Viagem iniciada: ${f.name}")
            }
            ACTION_STOP_TRIP -> { tripWriter?.close(); tripWriter = null; AppLog.i("TRIP", "Viagem encerrada") }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        fused.removeLocationUpdates(callback)
        tripWriter?.close()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(i: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val ch = "telemetry"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ch, "Telemetria", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, ch)
            .setContentTitle("RoadLive").setContentText("Lendo GPS em tempo real")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation).setOngoing(true).build()
    }

    companion object {
        const val ACTION_START_TRIP = "br.roadlive.START_TRIP"
        const val ACTION_STOP_TRIP = "br.roadlive.STOP_TRIP"
        fun start(c: Context) = c.startForegroundService(Intent(c, TelemetryService::class.java))
        fun trip(c: Context, start: Boolean) = c.startService(
            Intent(c, TelemetryService::class.java).setAction(if (start) ACTION_START_TRIP else ACTION_STOP_TRIP))
    }
}

/** Barramento em memória entre o serviço e a UI/encoder. */
object TelemetryBus {
    private val _flow = MutableStateFlow(TelemetrySample(timestamp = 0L))
    val flow: StateFlow<TelemetrySample> = _flow
    private val pix = java.util.concurrent.ConcurrentLinkedQueue<PixEvent>()

    fun publish(s: TelemetrySample) { _flow.value = s }
    fun pushPix(e: PixEvent) { pix.add(e) }
    fun drainPix(): List<PixEvent> = buildList { while (true) add(pix.poll() ?: break) }
}
