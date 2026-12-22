package mx.viernes.escucha

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Deja pasar al reconocedor solo los trozos con sonido. En modo chat se busca «viernes» todo el tiempo y
 * reconocer el silencio gastaría batería sin motivo.
 */
class PuertaVoz(private val bloquesPrevios: Int = 12, private val bloquesCola: Int = 25) {

    enum class Paso { CERRADA, ABIERTA, SE_CIERRA }

    private val previos = ArrayDeque<ShortArray>()
    private var piso = 60.0
    private var cola = 0

    /** Entrega a `destino` lo que haya que reconocer, con los ~0.4 s anteriores al sonido. */
    fun pasar(bloque: ShortArray, destino: (ShortArray) -> Unit): Paso {
        var suma = 0.0
        for (x in bloque) suma += x.toDouble() * x
        val nivel = sqrt(suma / bloque.size)
        val suena = nivel > max(MINIMO, piso * FACTOR)
        // El piso baja rápido y sube despacio: un ruido constante deja de contar como sonido.
        piso += (nivel - piso) * (if (nivel < piso) 0.1 else 0.003)

        if (suena) {
            if (cola == 0) {
                for (p in previos) destino(p)
                previos.clear()
            }
            cola = bloquesCola
        } else if (cola > 0) {
            cola--
        } else {
            if (previos.size >= bloquesPrevios) previos.removeFirst()
            previos.addLast(bloque.copyOf())
            return Paso.CERRADA
        }
        destino(bloque)
        return if (cola == 0) Paso.SE_CIERRA else Paso.ABIERTA
    }

    fun reiniciar() {
        previos.clear()
        cola = 0
    }

    private companion object {
        const val MINIMO = 70.0
        const val FACTOR = 1.7
    }
}
