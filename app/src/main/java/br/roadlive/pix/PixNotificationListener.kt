package br.roadlive.pix

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import br.roadlive.diagnostics.AppLog
import br.roadlive.location.PixEvent
import br.roadlive.location.TelemetryBus

/**
 * Lê notificações de apps configurados (LivePix, bancos) e transforma em alertas de Pix.
 * O usuário precisa conceder "Acesso a notificações" manualmente nas configurações do Android.
 *
 * Só são processados pacotes da lista permitida (configurável) — nada mais é lido ou guardado.
 * O parser abaixo é deliberadamente simples (valor "R$ x,xx" + texto); ajuste ao formato real
 * das notificações do seu app/banco.
 */
class PixNotificationListener : NotificationListenerService() {

    private val allowed = setOf("com.livepix.app", "br.com.tipa.ai") // edite em Configurações

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in allowed) return
        val ex = sbn.notification.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val amount = Regex("""R\$\s?\d+(?:\.\d{3})*(?:,\d{2})?""").find("$title $text")?.value ?: return
        AppLog.i("PIX", "Pix recebido: $amount")
        TelemetryBus.pushPix(PixEvent(donor = title.ifBlank { "Anônimo" }, amount = amount, message = text, at = System.currentTimeMillis()))
    }
}
