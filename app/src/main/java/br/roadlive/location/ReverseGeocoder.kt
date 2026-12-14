package br.roadlive.location

import android.content.Context
import android.location.Geocoder
import android.location.Location
import br.roadlive.diagnostics.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

data class Address(val street: String, val district: String, val city: String)

/**
 * Geocodificação reversa: Geocoder do Android primeiro; Nominatim/OSM como fallback.
 * Cache por proximidade (~25 m) para respeitar limites do Nominatim (1 req/s) e economizar dados.
 * O [http] deve ser um OkHttpClient com socketFactory da rede CELULAR.
 */
class ReverseGeocoder(private val ctx: Context, private val http: OkHttpClient) {

    private var lastLoc: Location? = null
    private var lastAddr: Address? = null
    private var lastNominatimAt = 0L

    suspend fun resolve(loc: Location): Address? {
        val prev = lastLoc
        if (prev != null && lastAddr != null && prev.distanceTo(loc) < 25f) return lastAddr

        val addr = viaGeocoder(loc) ?: viaNominatim(loc)
        if (addr != null) { lastLoc = loc; lastAddr = addr }
        return addr ?: lastAddr // mantém o último endereço REAL conhecido, nunca inventa
    }

    @Suppress("DEPRECATION")
    private suspend fun viaGeocoder(loc: Location): Address? {
        if (!Geocoder.isPresent()) return null
        val g = Geocoder(ctx, Locale("pt", "BR"))
        return runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                suspendCancellableCoroutine<Address?> { cont ->
                    g.getFromLocation(loc.latitude, loc.longitude, 1) { list ->
                        cont.resume(list.firstOrNull()?.let {
                            Address(
                                it.thoroughfare ?: it.featureName ?: "",
                                it.subLocality ?: "",
                                listOfNotNull(it.subAdminArea ?: it.locality, it.adminArea).joinToString(" - ")
                            )
                        })
                    }
                }
            } else withContext(Dispatchers.IO) {
                g.getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.let {
                    Address(
                        it.thoroughfare ?: it.featureName ?: "",
                        it.subLocality ?: "",
                        listOfNotNull(it.subAdminArea ?: it.locality, it.adminArea).joinToString(" - ")
                    )
                }
            }
        }.onFailure { AppLog.w("GEO", "Geocoder falhou: ${it.message}") }.getOrNull()
    }

    private suspend fun viaNominatim(loc: Location): Address? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastNominatimAt < 1100) return@withContext null
        lastNominatimAt = now
        runCatching {
            val req = Request.Builder()
                .url("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18&addressdetails=1" +
                        "&accept-language=pt-BR&lat=${loc.latitude}&lon=${loc.longitude}")
                .header("User-Agent", "RoadLive/1.0 (Android)") // exigido pela política do Nominatim
                .build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val a = JSONObject(r.body!!.string()).getJSONObject("address")
                Address(
                    a.optString("road", a.optString("highway", "")),
                    a.optString("suburb", a.optString("neighbourhood", a.optString("quarter", ""))),
                    listOf(
                        a.optString("city", a.optString("town", a.optString("municipality", a.optString("village", "")))),
                        a.optString("state_code", a.optString("state", ""))
                    ).filter { it.isNotBlank() }.joinToString(" - ")
                )
            }
        }.onFailure { AppLog.w("GEO", "Nominatim falhou: ${it.message}") }.getOrNull()
    }
}
