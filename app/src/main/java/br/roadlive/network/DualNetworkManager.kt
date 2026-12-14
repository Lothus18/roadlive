package br.roadlive.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import br.roadlive.diagnostics.AppLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rede dupla: Wi-Fi da dashcam (sem internet) + dados móveis (internet) ao mesmo tempo.
 *
 * - [cameraWifi]: rede Wi-Fi para onde o tráfego RTSP deve ir. Os sockets do player
 *   precisam ser criados via [Network.socketFactory] (ou o processo todo preso com
 *   bindProcessToNetwork — ver [bindProcessToCameraWifi]).
 * - [cellular]: rede móvel validada, usada por RTMP, OkHttp (APIs, geocoder, chat).
 *
 * Observação: ao pedir uma rede Wi-Fi sem NET_CAPABILITY_INTERNET, o Android costuma mostrar
 * "Rede sem internet, manter conexão?". O usuário deve aceitar para o Wi-Fi não ser descartado.
 */
@Singleton
class DualNetworkManager @Inject constructor(@ApplicationContext private val ctx: Context) {

    private val cm = ctx.getSystemService(ConnectivityManager::class.java)

    private val _cameraWifi = MutableStateFlow<Network?>(null)
    val cameraWifi: StateFlow<Network?> = _cameraWifi

    private val _cellular = MutableStateFlow<Network?>(null)
    val cellular: StateFlow<Network?> = _cellular

    private val wifiCb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            AppLog.i("NET", "Wi-Fi da câmera disponível: $network")
            _cameraWifi.value = network
        }
        override fun onLost(network: Network) {
            AppLog.w("NET", "Wi-Fi da câmera perdido")
            if (_cameraWifi.value == network) _cameraWifi.value = null
        }
    }

    private val cellCb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            AppLog.i("NET", "Dados móveis disponíveis")
            _cellular.value = network
        }
        override fun onLost(network: Network) {
            AppLog.w("NET", "Dados móveis perdidos")
            if (_cellular.value == network) _cellular.value = null
        }
    }

    private var started = false

    fun start() {
        if (started) return
        started = true
        // Wi-Fi: NÃO exigimos INTERNET (a dashcam não tem).
        val wifiReq = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        // Celular: exigimos INTERNET + VALIDATED para só usar quando realmente há dados.
        val cellReq = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()
        cm.requestNetwork(wifiReq, wifiCb)
        cm.requestNetwork(cellReq, cellCb)
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { cm.unregisterNetworkCallback(wifiCb) }
        runCatching { cm.unregisterNetworkCallback(cellCb) }
        _cameraWifi.value = null
        _cellular.value = null
    }

    /** Socket factory do Wi-Fi da câmera (RTSP). Null se não conectado. */
    fun cameraSocketFactory() = _cameraWifi.value?.socketFactory

    /** OkHttp (geocoder, APIs, chat) deve sempre sair pelo celular quando disponível. */
    fun cellularSocketFactory() = _cellular.value?.socketFactory

    /**
     * Alternativa simples: prender TODO o processo ao Wi-Fi da câmera. Só use se o player
     * não permitir socket factory customizada — nesse caso RTMP/OkHttp precisarão usar
     * Network.bindSocket() explicitamente no celular.
     */
    fun bindProcessToCameraWifi(): Boolean = _cameraWifi.value?.let { cm.bindProcessToNetwork(it) } ?: false
}
