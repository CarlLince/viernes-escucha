package mx.viernes.escucha

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Habla con el chat de Viernes (chat.py, en Termux). No se debe llamar desde el hilo principal. */
object ChatCliente {
    const val BASE = "http://127.0.0.1:47640"

    /** codigo 0 = el chat no contesta. */
    class Respuesta(val codigo: Int, val datos: JSONObject)

    /** Clave del chat: sale de la que ya se compartió con «Vincular pantalla con Termux», sin enviarla. */
    fun clave(c: Context): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(Ajustes.pantallaToken(c).toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal("viernes-chat".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun pedir(c: Context, metodo: String, ruta: String, cuerpo: JSONObject? = null, limiteMs: Int = 5000): Respuesta {
        var conexion: HttpURLConnection? = null
        return try {
            val con = URL(BASE + ruta).openConnection() as HttpURLConnection
            conexion = con
            con.requestMethod = metodo
            con.connectTimeout = 2000
            con.readTimeout = limiteMs
            con.useCaches = false
            con.setRequestProperty("X-Viernes-Clave", clave(c))
            if (cuerpo != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", "application/json")
                con.outputStream.use { it.write(cuerpo.toString().toByteArray(Charsets.UTF_8)) }
            }
            val codigo = con.responseCode
            val flujo = if (codigo < 400) con.inputStream else con.errorStream
            val texto = flujo?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            Respuesta(codigo, if (texto.isEmpty()) JSONObject() else JSONObject(texto))
        } catch (e: Exception) {
            Respuesta(0, JSONObject())
        } finally {
            conexion?.disconnect()
        }
    }
}
