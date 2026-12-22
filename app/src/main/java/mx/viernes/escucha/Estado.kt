package mx.viernes.escucha

/** Estado compartido entre el servicio y la pantalla (viven en el mismo proceso). */
object Estado {
    @Volatile var escuchando = false
    @Volatile var fase = "Detenido"
    @Volatile var aplausosDobles = 0
    @Volatile var picoActual = 0
    @Volatile var ruido = 0
    @Volatile var mensaje = ""
    @Volatile var ultimaActivacion = "ninguna"
    @Volatile var descargando = false

    /** Último golpe analizado por el detector (sirve para ajustar la sensibilidad). */
    @Volatile var golpe = "ninguno"

    /** Último motivo por el que se descartó un sonido. */
    @Volatile var rechazo = "ninguno"

    /** Mientras Viernes está en marcha en Termux, la escucha se pausa hasta esta hora (ms). */
    @Volatile var pausaHastaMs = 0L

    /** Lo activa FinReceiver cuando Viernes termina. */
    @Volatile var reanudar = false

    /** El chat está abierto y se puede despertar con solo decir «viernes», sin aplausos. */
    @Volatile var modoChat = false

    /** Qué hace el chat: reposo, escuchando, pensando o hablando. */
    @Volatile var faseChat = "reposo"
}
