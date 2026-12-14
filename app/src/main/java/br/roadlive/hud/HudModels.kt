package br.roadlive.hud

import kotlinx.serialization.Serializable

enum class WidgetType(val label: String) {
    MAP("Mini-mapa"),
    ADDRESS_BAR("Barra Rua/Bairro/Cidade"),
    SPEEDOMETER("Velocímetro"),
    PIX_QR("QR Code Pix"),
    PIX_ALERT("Alertas de Pix"),
    CHAT("Chat da live"),
}

enum class WidgetShape { RECT, SQUARE, ROUND }

/**
 * Posição e tamanho são NORMALIZADOS (0..1) em relação ao quadro de vídeo de saída,
 * assim o layout é idêntico na prévia, na live (OpenGL) e no render offline (FFmpeg).
 */
@Serializable
data class HudWidget(
    val type: WidgetType,
    val enabled: Boolean = true,
    val x: Float = 0.02f,
    val y: Float = 0.02f,
    val w: Float = 0.25f,
    val h: Float = 0.25f,
    val scale: Float = 1f,
    val bgAlpha: Float = 0.6f,
    val shape: WidgetShape = WidgetShape.RECT,
    val compact: Boolean = false,
    val text: String = "",          // ex.: "Apoie a viagem!"
    val mapStyle: String = "dark",  // light | dark | satellite
)

@Serializable
data class HudLayout(val name: String, val widgets: List<HudWidget>) {
    companion object {
        fun default(name: String) = HudLayout(name, listOf(
            HudWidget(WidgetType.MAP, x = 0.02f, y = 0.60f, w = 0.22f, h = 0.38f, shape = WidgetShape.ROUND),
            HudWidget(WidgetType.ADDRESS_BAR, x = 0.26f, y = 0.90f, w = 0.48f, h = 0.08f),
            HudWidget(WidgetType.SPEEDOMETER, x = 0.84f, y = 0.80f, w = 0.14f, h = 0.18f, shape = WidgetShape.ROUND),
            HudWidget(WidgetType.PIX_QR, x = 0.84f, y = 0.02f, w = 0.14f, h = 0.25f, text = "Apoie a viagem!"),
            HudWidget(WidgetType.PIX_ALERT, x = 0.30f, y = 0.05f, w = 0.40f, h = 0.15f),
            HudWidget(WidgetType.CHAT, enabled = false, x = 0.02f, y = 0.10f, w = 0.25f, h = 0.45f),
        ))
    }
}
