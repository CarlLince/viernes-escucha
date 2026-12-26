package mx.viernes.escucha

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.os.Build

/**
 * La notificación del chat: se responde desde ella, enciende o apaga la voz y muestra qué hace Viernes.
 * El orbe cambia de color igual que en el chat: azul en calma, verde escuchando, naranja trabajando.
 */
object ChatNotificacion {
    const val ID = 20
    const val RESPUESTA = "respuesta"
    private const val CANAL = "chat"
    private const val ATAJO = "viernes-chat"
    private const val FONDO = 0xFF05090D.toInt()
    private val orbes = HashMap<String, Icon>()

    /** Lo último que se sabe del chat; ChatService la reemplaza entera con cada cambio. */
    data class Mensaje(val rol: String, val texto: String, val hora: Long)

    /** Un comando que espera a que el usuario toque Permitir o Rechazar. */
    data class Permiso(val id: String, val comando: String, val explicacion: String)

    data class Datos(
        val permiso: Permiso? = null,
        val conectado: Boolean = false,
        val fase: String = "reposo",
        val voz: Boolean = false,
        val nota: String = "",
        /** Hay una orden en marcha, que se puede detener. */
        val ocupado: Boolean = false,
        /** Está en una conversación por voz; si no, solo espera la palabra «viernes». */
        val atiende: Boolean = false,
        val id: String = "",
        val mensajes: List<Mensaje> = emptyList(),
        val pendientes: List<Mensaje> = emptyList(),
    )

    @Volatile
    var datos = Datos()

    fun preparar(c: Context) {
        val canal = NotificationChannel(CANAL, "Chat de Viernes", NotificationManager.IMPORTANCE_HIGH)
        canal.description = "Responder a Viernes desde cualquier app"
        canal.setShowBadge(false)
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        try {
            // Con un acceso directo de larga vida, Android la trata como una conversación.
            val atajo = ShortcutInfo.Builder(c, ATAJO)
                .setShortLabel("Viernes")
                .setIcon(orbe("reposo"))
                .setPerson(viernes("reposo"))
                .setLongLived(true)
                .setIntent(Intent(c, ChatActivity::class.java).setAction(Intent.ACTION_MAIN))
                .build()
            c.getSystemService(ShortcutManager::class.java).addDynamicShortcuts(listOf(atajo))
        } catch (e: Exception) {
            // sin acceso directo sigue siendo una notificación normal
        }
    }

    private fun viernes(fase: String): Person =
        Person.Builder().setName("Viernes").setKey("viernes").setIcon(orbe(fase)).setImportant(true).build()

    fun oyendo(c: Context): Boolean = Estado.escuchando && Ajustes.oirEnChat(c)

    private fun textoFase(c: Context, d: Datos): String = when {
        !d.conectado -> "Conectando…"
        d.permiso != null -> "Necesito tu permiso"
        d.fase == "escuchando" -> "Te escucho…"
        d.fase == "pensando" -> "Trabajando…"
        d.fase == "hablando" -> "Hablando…"
        d.nota.isNotEmpty() -> d.nota
        d.atiende -> "Te escucho…"
        oyendo(c) -> "En espera: di «viernes»"
        EscuchaService.puedeOir(c) -> "No te escucho"
        else -> "En línea"
    }

    /** `alertar`: suena y se asoma (respuesta nueva); si no, solo se actualiza en silencio. */
    fun construir(c: Context, alertar: Boolean = false): Notification {
        val d = datos
        val fase = if (d.conectado) d.fase else "reposo"
        val fijos = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val abrir = PendingIntent.getActivity(
            c, 20,
            Intent(c, ChatActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(ChatActivity.DESDE_AVISO, true),
            fijos
        )

        val estilo = Notification.MessagingStyle(Person.Builder().setName("Tú").setKey("usuario").build())
        val quien = viernes(fase)
        val enCamino = d.pendientes.filter { p ->
            d.mensajes.none { it.rol == "usuario" && it.hora >= p.hora - 1000 && it.texto == p.texto.take(1000) }
        }
        val mensajes = (d.mensajes + enCamino).takeLast(6)
        for (m in mensajes) {
            // Android usa null para «tú».
            estilo.addMessage(sinFormato(m.texto), m.hora, if (m.rol == "usuario") null else quien)
        }
        val permiso = d.permiso
        if (permiso != null) {
            estilo.addMessage(
                permiso.explicacion.trimEnd('.', ' ') + ". ¿Lo permites?\n" + permiso.comando.take(300),
                System.currentTimeMillis(), quien
            )
        } else if (mensajes.isEmpty()) {
            estilo.addMessage("¿Qué necesitas, jefe? Respóndeme aquí mismo.", System.currentTimeMillis(), quien)
        }

        val n = Notification.Builder(c, CANAL)
            .setSmallIcon(R.drawable.ic_aviso)
            .setLargeIcon(orbe(fase))
            .setContentTitle("Viernes")
            .setSubText(textoFase(c, d))
            .setStyle(estilo)
            .setColor(colorFase(fase))
            .setContentIntent(abrir)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setShortcutId(ATAJO)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(!alertar)

        if (permiso != null) {
            n.addAction(botonPermiso(c, permiso.id, false))
            n.addAction(botonPermiso(c, permiso.id, true))
        } else if (d.conectado) {
            val entrada = RemoteInput.Builder(RESPUESTA).setLabel("Escribe a Viernes").build()
            // Android escribe la respuesta dentro de este intent, así que no puede ser inmutable.
            val responder = PendingIntent.getService(
                c, 21, Intent(c, ChatService::class.java).setAction(ChatService.ACCION_RESPONDER),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            n.addAction(
                Notification.Action.Builder(icono(c, android.R.drawable.ic_menu_send), "Responder", responder)
                    .addRemoteInput(entrada)
                    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                    .setAllowGeneratedReplies(false)
                    .build()
            )
            val voz = PendingIntent.getService(
                c, if (d.voz) 22 else 23,
                Intent(c, ChatService::class.java)
                    .setAction(if (d.voz) ChatService.ACCION_CALLAR else ChatService.ACCION_HABLAR),
                fijos
            )
            n.addAction(
                Notification.Action.Builder(
                    icono(c, if (d.voz) android.R.drawable.ic_lock_silent_mode else android.R.drawable.ic_lock_silent_mode_off),
                    if (d.voz) "Quitar voz" else "Activar voz", voz
                ).build()
            )
            // Android solo enseña tres botones: mientras trabaja, el tercero es el de detenerlo.
            if (d.ocupado) {
                val parar = PendingIntent.getService(
                    c, 27, Intent(c, ChatService::class.java).setAction(ChatService.ACCION_PARAR), fijos
                )
                n.addAction(
                    Notification.Action.Builder(
                        icono(c, android.R.drawable.ic_menu_close_clear_cancel), "Detener acción", parar
                    ).build()
                )
            } else if (EscuchaService.puedeOir(c)) {
                val oir = if (d.atiende) {
                    PendingIntent.getService(
                        c, 28, Intent(c, ChatService::class.java).setAction(ChatService.ACCION_DORMIR), fijos
                    )
                } else {
                    PendingIntent.getService(
                        c, 24, Intent(c, EscuchaService::class.java).setAction(EscuchaService.ACCION_ATENDER), fijos
                    )
                }
                n.addAction(
                    Notification.Action.Builder(
                        icono(c, android.R.drawable.ic_btn_speak_now), if (d.atiende) "Deja de oírme" else "Escúchame", oir
                    ).build()
                )
            }
        }
        return n.build()
    }

    private fun botonPermiso(c: Context, id: String, permitir: Boolean): Notification.Action {
        val intent = Intent(c, ChatService::class.java)
            .setAction(if (permitir) ChatService.ACCION_PERMITIR else ChatService.ACCION_RECHAZAR)
            .putExtra(ChatService.EXTRA_PERMISO, id)
        val alTocar = PendingIntent.getService(
            c, if (permitir) 25 else 26, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val boton = Notification.Action.Builder(
            icono(c, if (permitir) android.R.drawable.ic_menu_save else android.R.drawable.ic_menu_close_clear_cancel),
            if (permitir) "Permitir" else "Rechazar", alTocar
        )
        // Con el celular bloqueado, permitir exige desbloquearlo.
        if (permitir && Build.VERSION.SDK_INT >= 31) boton.setAuthenticationRequired(true)
        return boton.build()
    }

    private fun icono(c: Context, recurso: Int): Icon = Icon.createWithResource(c, recurso)

    /** Las notificaciones no muestran markdown. */
    private fun sinFormato(texto: String): String =
        texto.replace("```", "").replace("**", "").replace("`", "").trim()

    private fun colorFase(fase: String): Int = when (fase) {
        "escuchando" -> 0xFF3DDC97.toInt()
        "pensando" -> 0xFFFFB04C.toInt()
        else -> 0xFF4CC4FF.toInt()
    }

    /** El orbe del chat, dibujado para el icono de la notificación. */
    @Synchronized
    private fun orbe(fase: String): Icon = orbes.getOrPut(fase) {
        val lado = 192
        val centro = lado / 2f
        val color = colorFase(fase)
        val mapa = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(mapa)
        val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        pincel.color = FONDO
        lienzo.drawCircle(centro, centro, centro, pincel)
        val transparente = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))
        val brillo = Color.argb(if (fase == "hablando") 230 else 140, Color.red(color), Color.green(color), Color.blue(color))
        pincel.shader = RadialGradient(centro, centro, 84f, brillo, transparente, Shader.TileMode.CLAMP)
        lienzo.drawCircle(centro, centro, 84f, pincel)
        pincel.shader = null
        pincel.color = color
        lienzo.drawCircle(centro, centro, if (fase == "hablando") 46f else 38f, pincel)
        pincel.style = Paint.Style.STROKE
        pincel.strokeWidth = 6f
        if (fase != "escuchando") pincel.pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
        lienzo.drawCircle(centro, centro, 70f, pincel)
        Icon.createWithBitmap(mapa)
    }
}
