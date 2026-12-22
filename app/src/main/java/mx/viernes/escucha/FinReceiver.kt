package mx.viernes.escucha

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Viernes (en Termux) avisa aquí cuando termina, para que la escucha se reanude. */
class FinReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Con el chat abierto manda ChatService: reanudar aquí cortaría la orden que se está grabando.
        if (!ChatNotificacion.datos.conectado) Estado.reanudar = true
    }
}
