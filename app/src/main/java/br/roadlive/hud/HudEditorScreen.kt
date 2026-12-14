package br.roadlive.hud

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private const val SNAP = 0.015f // distância (normalizada) para as guias magnéticas

/**
 * Editor de HUD. Canvas 16:9 representando o quadro de saída.
 *  - Arrastar: move o widget (com guias magnéticas em bordas/centro e alinhamento entre widgets)
 *  - Alça no canto inferior direito: redimensiona
 *  - Pinça em cima do widget: escala
 *  - Painel inferior: olho (ativar/desativar), opacidade, formato, compacto
 */
@Composable
fun HudEditorScreen(layout: HudLayout, onChange: (HudLayout) -> Unit) {
    var selected by remember { mutableStateOf<WidgetType?>(null) }
    var canvas by remember { mutableStateOf(IntSize.Zero) }
    var guideX by remember { mutableStateOf<Float?>(null) }
    var guideY by remember { mutableStateOf<Float?>(null) }

    fun update(t: WidgetType, f: (HudWidget) -> HudWidget) =
        onChange(layout.copy(widgets = layout.widgets.map { if (it.type == t) f(it) else it }))

    Column(Modifier.fillMaxSize().background(Color(0xFF101114))) {
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(12.dp)
                .aspectRatio(16f / 9f).align(Alignment.CenterHorizontally)
                .background(Color(0xFF1B1D22))
                .onSizeChanged { canvas = it }
                .drawBehind {
                    guideX?.let { drawLine(Color.Cyan, Offset(it * size.width, 0f), Offset(it * size.width, size.height), 2f) }
                    guideY?.let { drawLine(Color.Cyan, Offset(0f, it * size.height), Offset(size.width, it * size.height), 2f) }
                }
        ) {
            val d = LocalDensity.current
            layout.widgets.filter { it.enabled }.forEach { w ->
                val shape = when (w.shape) {
                    WidgetShape.ROUND -> CircleShape
                    else -> RoundedCornerShape(8.dp)
                }
                Box(
                    Modifier
                        .offset { androidx.compose.ui.unit.IntOffset((w.x * canvas.width).toInt(), (w.y * canvas.height).toInt()) }
                        .size(
                            with(d) { (w.w * canvas.width).toDp() },
                            with(d) { (if (w.shape == WidgetShape.RECT) w.h else w.w * canvas.width / canvas.height.coerceAtLeast(1)).times(canvas.height).toDp() }
                        )
                        .graphicsLayer { scaleX = w.scale; scaleY = w.scale }
                        .clip(shape)
                        .background(Color.Black.copy(alpha = w.bgAlpha))
                        .border(if (selected == w.type) 2.dp else 1.dp,
                            if (selected == w.type) Color.Cyan else Color.White.copy(0.3f), shape)
                        .pointerInput(w.type, canvas) {
                            detectDragGestures(
                                onDragStart = { selected = w.type },
                                onDragEnd = { guideX = null; guideY = null },
                            ) { change, drag ->
                                change.consume()
                                if (canvas.width == 0) return@detectDragGestures
                                var nx = (w.x + drag.x / canvas.width).coerceIn(0f, 1f - w.w)
                                var ny = (w.y + drag.y / canvas.height).coerceIn(0f, 1f - w.h)
                                guideX = null; guideY = null
                                // Guias: bordas, centro e alinhamento com os outros widgets
                                val xs = mutableListOf(0f, 0.5f - w.w / 2, 1f - w.w)
                                val ys = mutableListOf(0f, 0.5f - w.h / 2, 1f - w.h)
                                layout.widgets.filter { it.enabled && it.type != w.type }.forEach {
                                    xs += listOf(it.x, it.x + it.w - w.w); ys += listOf(it.y, it.y + it.h - w.h)
                                }
                                xs.firstOrNull { abs(it - nx) < SNAP }?.let { nx = it; guideX = it + 0f }
                                ys.firstOrNull { abs(it - ny) < SNAP }?.let { ny = it; guideY = it + 0f }
                                update(w.type) { it.copy(x = nx, y = ny) }
                            }
                        }
                        .pointerInput(w.type) {
                            detectTransformGestures { _, _, zoom, _ ->
                                update(w.type) { it.copy(scale = (it.scale * zoom).coerceIn(0.4f, 3f)) }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(w.type.label, color = Color.White, style = MaterialTheme.typography.labelSmall)
                    // Alça de redimensionamento
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(22.dp).background(Color.Cyan.copy(0.8f))
                            .pointerInput(w.type, canvas) {
                                detectDragGestures { c, drag ->
                                    c.consume()
                                    if (canvas.width == 0) return@detectDragGestures
                                    update(w.type) {
                                        it.copy(
                                            w = (it.w + drag.x / canvas.width).coerceIn(0.06f, 1f - it.x),
                                            h = (it.h + drag.y / canvas.height).coerceIn(0.05f, 1f - it.y),
                                        )
                                    }
                                }
                            }
                    )
                }
            }
        }

        // Painel de controles por widget
        LazyWidgetPanel(layout, selected, ::update) { selected = it }
    }
}

@Composable
private fun LazyWidgetPanel(
    layout: HudLayout,
    selected: WidgetType?,
    update: (WidgetType, (HudWidget) -> HudWidget) -> Unit,
    select: (WidgetType) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF16181D)).padding(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            layout.widgets.forEach { w ->
                FilterChip(
                    selected = selected == w.type,
                    onClick = { select(w.type) },
                    label = { Text(w.type.label, maxLines = 1) },
                    leadingIcon = {
                        IconButton(onClick = { update(w.type) { it.copy(enabled = !it.enabled) } }, Modifier.size(20.dp)) {
                            Icon(if (w.enabled) Icons.Default.Visibility else Icons.Default.VisibilityOff, null)
                        }
                    }
                )
            }
        }
        val sel = layout.widgets.firstOrNull { it.type == selected } ?: return
        Spacer(Modifier.height(6.dp))
        Text("Opacidade do fundo", color = Color.White, style = MaterialTheme.typography.labelSmall)
        Slider(sel.bgAlpha, { v -> update(sel.type) { it.copy(bgAlpha = v) } })
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            WidgetShape.values().forEach { s ->
                FilterChip(sel.shape == s, { update(sel.type) { it.copy(shape = s) } }, { Text(s.name) })
            }
            FilterChip(sel.compact, { update(sel.type) { it.copy(compact = !it.compact) } }, { Text("Compacto") })
        }
    }
}
