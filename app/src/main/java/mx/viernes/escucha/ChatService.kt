package mx.viernes.escucha

import android.app.NotificationManager
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Mantiene la notificación del chat mientras `viernes --chat` está abierto en Termux.
 *
 * Espera los cambios del chat (una petición que se queda abierta, sin sondeo), envía lo que se responde
 * desde la notificación y le dice a EscuchaService cuándo oír «viernes». Se cierra sola con el chat.
 */
class ChatService : Service() {

    companion object {
        const val ACCION_RESPONDER = "mx.viernes.escucha.RESPONDER"
        const val ACCION_HABLAR = "mx.viernes.escucha.HABLAR"
        const val ACCION_CALLAR = "mx.viernes.escucha.CALLAR"
        const val ACCION_DORMIR = "mx.viernes.escucha.DORMIR"
        const val ACCION_PARAR = "mx.viernes.escucha.PARAR"
        const val ACCION_PERMITIR = "mx.viernes.escucha.PERMITIR"
        const val ACCION_RECHAZAR = "mx.viernes.escucha.RECHAZAR"
        const val EXTRA_PERMISO = "permiso"
        private const val FALLOS_AL_ABRIR = 40
        private const val FALLOS_AL_CERRAR = 5
        private const val TURNO_MS = 250_000 // chat.py espera hasta 240 s a que acabe la orden anterior

        /** true mientras el usuario mira el chat dentro de la app: no hace falta avisarle. */
        @Volatile
        var viendoChat = false

        @Volatile
        private var activo: ChatService? = null

        /** Vuelve a dibujar la notificación (por ejemplo, al empezar o dejar de oír «viernes»). */
        fun refrescar() {
            activo?.mostrar()
        }

        fun iniciar(c: Context) {
            c.startForegroundService(Intent(c, ChatService::class.java))
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private val envios = Executors.newSingleThreadExecutor() // de uno en uno: conserva el orden
    private var hilo: Thread? = null

    @Volatile
    private var detener = false
    private var ultimaRespuesta = -1L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        primerPlano()
        activo = this
        if (hilo?.isAlive != true) {
            detener = false
            val nuevo = Thread({ seguir() }, "viernes-chat")
            hilo = nuevo
            nuevo.start()
        }
        when (intent?.action) {
            ACCION_RESPONDER -> {
                val texto = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(ChatNotificacion.RESPUESTA)?.toString()?.trim() ?: ""
                if (texto.isEmpty()) mostrar() else enviar(texto)
            }
            ACCION_HABLAR -> cambiarVoz(true)
            ACCION_CALLAR -> cambiarVoz(false)
            ACCION_DORMIR -> pedir("/api/oir", JSONObject().put("activa", false))
            ACCION_PARAR -> pedir("/api/detener", JSONObject())
            ACCION_PERMITIR -> decidir(intent.getStringExtra(EXTRA_PERMISO), true)
            ACCION_RECHAZAR -> decidir(intent.getStringExtra(EXTRA_PERMISO), false)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        detener = true
        activo = null
        Estado.modoChat = false
        ChatNotificacion.datos = ChatNotificacion.Datos()
        CaraFlotanteService.ajustar()
        ui.removeCallbacksAndMessages(null)
        envios.shutdownNow()
        super.onDestroy()
    }

    private fun primerPlano() {
        ChatNotificacion.preparar(this)
        val n = ChatNotificacion.construir(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ChatNotificacion.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ChatNotificacion.ID, n)
        }
    }

    private fun mostrar(alertar: Boolean = false) {
        ui.post {
            if (!detener) {
                getSystemService(NotificationManager::class.java)
                    .notify(ChatNotificacion.ID, ChatNotificacion.construir(this, alertar))
            }
        }
    }

    private fun cambiar(cambio: (ChatNotificacion.Datos) -> ChatNotificacion.Datos) {
        synchronized(ChatNotificacion) { ChatNotificacion.datos = cambio(ChatNotificacion.datos) }
    }

    // ---------------------------------------------------------------- estado del chat

    private fun seguir() {
        var version = -1L
        var fallos = 0
        var visto = false
        while (!detener) {
            val r = ChatCliente.pedir(this, "GET", "/api/estado?version=$version&espera=25", null, 35_000)
            if (detener) return
            if (r.codigo == 200) {
                fallos = 0
                visto = true
                version = r.datos.optLong("version", -1L)
                aplicar(r.datos)
                continue
            }
            if (r.codigo == 401) {
                aviso("Vuelve a tocar «Vincular pantalla con Termux» en Viernes Escucha para usar el chat.")
                break
            }
            fallos++
            if (fallos >= (if (visto) FALLOS_AL_CERRAR else FALLOS_AL_ABRIR)) break
            try {
                Thread.sleep(1000)
            } catch (e: InterruptedException) {
                break
            }
        }
        ui.post { cerrar() }
    }

    private fun cerrar() {
        detener = true
        Estado.modoChat = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun aplicar(j: JSONObject) {
        val lista = j.optJSONArray("mensajes")
        val mensajes = (0 until (lista?.length() ?: 0)).mapNotNull { i ->
            lista?.optJSONObject(i)?.let {
                ChatNotificacion.Mensaje(it.optString("rol"), it.optString("texto"), (it.optDouble("hora", 0.0) * 1000).toLong())
            }
        }
        val fase = j.optString("fase", "reposo")
        val antes = ChatNotificacion.datos
        val permiso = j.optJSONObject("permiso")?.let {
            ChatNotificacion.Permiso(it.optString("id"), it.optString("comando"), it.optString("explicacion"))
        }
        cambiar {
            it.copy(
                conectado = true, permiso = permiso, fase = fase, voz = j.optBoolean("voz"), nota = j.optString("nota"),
                ocupado = j.optBoolean("ocupado"), atiende = j.optBoolean("oye"),
                id = j.optString("id"), mensajes = mensajes
            )
        }
        Estado.faseChat = fase
        Estado.modoChat = Ajustes.oirEnChat(this)
        // El micrófono no se pausa con el chat abierto: así «viernes» también detiene lo que esté haciendo.
        if (Estado.pausaHastaMs > 0L) Estado.reanudar = true
        if (antes.ocupado != j.optBoolean("ocupado")) ui.post { CaraFlotanteService.ajustar() }

        // Una respuesta nueva suena y se asoma, salvo que ya la esté viendo o la vaya a oír.
        val respuesta = mensajes.lastOrNull { it.rol != "usuario" }?.hora ?: 0L
        val esNueva = ultimaRespuesta >= 0 && respuesta > ultimaRespuesta
        ultimaRespuesta = respuesta
        val pidePermiso = permiso != null && permiso.id != antes.permiso?.id
        val alertar = !viendoChat && (pidePermiso || (esNueva && !j.optBoolean("voz")))
        if (alertar || ChatNotificacion.datos != antes) mostrar(alertar)
    }

    // ---------------------------------------------------------------- acciones de la notificación

    private fun enviar(texto: String) {
        val pendiente = ChatNotificacion.Mensaje("usuario", texto, System.currentTimeMillis())
        cambiar { it.copy(pendientes = it.pendientes + pendiente) }
        mostrar()
        envios.execute {
            val id = ChatNotificacion.datos.id
            var r = mandar(id, texto)
            if (r.codigo == 404) r = mandar("", texto) // borraron esa conversación
            cambiar { it.copy(pendientes = it.pendientes - pendiente) }
            if (r.codigo != 202) {
                val motivo = r.datos.optString("error").ifEmpty { "El chat no contesta." }
                aviso("No se envió «" + texto.take(40) + "». " + motivo)
            }
            mostrar()
        }
    }

    private fun mandar(id: String, texto: String): ChatCliente.Respuesta = ChatCliente.pedir(
        this, "POST", "/api/mensajes", JSONObject().put("id", id).put("texto", texto).put("esperar", true), TURNO_MS
    )

    private fun cambiarVoz(activa: Boolean) = pedir("/api/voz", JSONObject().put("activa", activa))

    private fun pedir(ruta: String, cuerpo: JSONObject) {
        Thread {
            val r = ChatCliente.pedir(this, "POST", ruta, cuerpo)
            if (r.codigo == 404) {
                aviso("Actualiza Viernes en Termux para usar este botón.")
            } else if (r.codigo != 200) {
                aviso("No pude hacerlo: el chat no contesta.")
            }
        }.start()
    }

    private fun decidir(id: String?, permitir: Boolean) {
        Thread {
            val r = ChatCliente.pedir(this, "POST", "/api/permiso", JSONObject().put("id", id ?: "").put("permitir", permitir))
            if (r.codigo != 200) aviso(r.datos.optString("error").ifEmpty { "El chat no contesta." })
        }.start()
    }

    private fun aviso(texto: String) {
        ui.post { Toast.makeText(this, texto, Toast.LENGTH_LONG).show() }
    }
}
