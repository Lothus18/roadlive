package br.roadlive.location

import kotlinx.serialization.Serializable

/** Uma amostra REAL de telemetria. Nenhum valor é inventado: se não há fix, [hasFix] = false. */
@Serializable
data class TelemetrySample(
    val timestamp: Long,          // epoch ms
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val altitude: Double = 0.0,
    val bearing: Float = 0f,
    val speedKmh: Float = 0f,
    val accuracyM: Float = 0f,
    val street: String = "",
    val district: String = "",
    val city: String = "",        // "Cidade - UF"
    val hasFix: Boolean = false,
    val pixEvents: List<PixEvent> = emptyList(),
)

@Serializable
data class PixEvent(val donor: String, val amount: String, val message: String, val at: Long)

data class GpsStatus(val hasFix: Boolean, val label: String)
