package mx.viernes.escucha

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast

/**
 * El chat dentro de la app. La abre `viernes --chat` (viernes://chat), la notificación o el botón «Abrir el chat».
 * Si el chat no está en marcha, lo arranca en Termux.
 */
class ChatActivity : Activity() {

    companion object {
        /** La abrió la notificación: hay que mostrar la conversación que se veía en ella. */
        const val DESDE_AVISO = "desde_aviso"
        private const val PEDIR_ARCHIVOS = 3
    }

    private lateinit var web: WebView
    private lateinit var letrero: TextView
    private val ui = Handler(Looper.getMainLooper())
    private var cargada = false
    private var buscando = false
    private var visible = false
    private var permisosPedidos = false
    private var modeloAvisado = false
    private var esperaArchivos: ValueCallback<Array<Uri>>? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fondo = Color.rgb(5, 9, 13)
        window.statusBarColor = fondo
        window.navigationBarColor = fondo

        web = WebView(this)
        web.setBackgroundColor(fondo)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.webViewClient = object : WebViewClient() {
            // Aquí dentro solo vive el chat; cualquier otro enlace va al navegador.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.toString().startsWith(ChatCliente.BASE + "/")) return false
                if (url.scheme == "https" || url.scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, url))
                    } catch (e: Exception) {
                        // no hay navegador
                    }
                }
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            // Botones de fotos y documentos del chat.
            override fun onShowFileChooser(
                view: WebView, respuesta: ValueCallback<Array<Uri>>, opciones: FileChooserParams
            ): Boolean {
                esperaArchivos?.onReceiveValue(null)
                esperaArchivos = respuesta
                val soloFotos = opciones.acceptTypes.any { it.startsWith("image/") }
                val intent = Intent(Intent.ACTION_GET_CONTENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(if (soloFotos) "image/*" else "*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, opciones.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                return try {
                    startActivityForResult(Intent.createChooser(intent, if (soloFotos) "Elige fotos" else "Elige documentos"), PEDIR_ARCHIVOS)
                    true
                } catch (e: Exception) {
                    esperaArchivos = null
                    Toast.makeText(this@ChatActivity, "No hay una app para elegir archivos.", Toast.LENGTH_LONG).show()
                    false
                }
            }
        }
        letrero = TextView(this)
        letrero.setTextColor(Color.rgb(138, 162, 177))
        letrero.textSize = 16f
        letrero.gravity = Gravity.CENTER
        val margen = (24 * resources.displayMetrics.density).toInt()
        letrero.setPadding(margen, margen, margen, margen)
        letrero.setOnClickListener { conectar(true) }

        val raiz = FrameLayout(this)
        raiz.setBackgroundColor(fondo)
        raiz.addView(web, FrameLayout.LayoutParams(-1, -1))
        raiz.addView(letrero, FrameLayout.LayoutParams(-1, -1))
        setContentView(raiz)
        web.visibility = View.INVISIBLE
    }

    @Deprecated("Activity sin AndroidX: es la forma disponible")
    override fun onActivityResult(codigo: Int, resultado: Int, datos: Intent?) {
        if (codigo != PEDIR_ARCHIVOS) return
        val elegidos = ArrayList<Uri>()
        if (resultado == RESULT_OK && datos != null) {
            val varios = datos.clipData
            if (varios != null) {
                for (i in 0 until varios.itemCount) varios.getItemAt(i).uri?.let { elegidos.add(it) }
            } else {
                datos.data?.let { elegidos.add(it) }
            }
        }
        // Solo lo que entrega el selector de Android; nunca rutas internas de esta app.
        val validos = elegidos.filter { it.scheme == "content" && it.authority?.startsWith(packageName) != true }
        esperaArchivos?.onReceiveValue(if (validos.isEmpty()) null else validos.toTypedArray())
        esperaArchivos = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        ChatService.viendoChat = cargada
        CaraFlotanteService.ajustar()
        // Un enlace viernes://chat puede venir de cualquier página: ese no arranca nada en Termux.
        conectar(intent?.action != Intent.ACTION_VIEW)
    }

    override fun onPause() {
        visible = false
        ChatService.viendoChat = false
        CaraFlotanteService.ajustar()
        super.onPause()
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        web.destroy()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(codigo: Int, permisos: Array<String>, resultados: IntArray) {
        super.onRequestPermissionsResult(codigo, permisos, resultados)
        if (cargada) EscuchaService.iniciarEnChat(this)
    }

    private fun decir(texto: String) {
        letrero.text = texto
        letrero.visibility = View.VISIBLE
        web.visibility = View.INVISIBLE
    }

    private fun conectar(puedeArrancar: Boolean) {
        if (buscando) return
        buscando = true
        if (!cargada) decir("Buscando a Viernes…")
        val contexto = applicationContext
        Thread {
            var r = ChatCliente.pedir(contexto, "GET", "/api/estado")
            var error: String? = null
            if (r.codigo == 0 && puedeArrancar) {
                ui.post { decir("Arrancando a Viernes en Termux…") }
                error = TermuxLauncher.lanzar(contexto, Ajustes.COMANDO_CHAT, segundoPlano = true)
                var intentos = 0
                while (error == null && r.codigo == 0 && intentos < 30) {
                    Thread.sleep(1000)
                    r = ChatCliente.pedir(contexto, "GET", "/api/estado")
                    intentos++
                }
            }
            val id = r.datos.optString("id")
            val clave = ChatCliente.clave(contexto)
            ui.post {
                buscando = false
                if (!isDestroyed) {
                    when (r.codigo) {
                        200 -> abrir(clave, id)
                        401 -> fallo("Falta vincular la app con Termux.\n\nAbre Viernes Escucha, toca «Vincular pantalla con Termux» y vuelve.")
                        404 -> fallo("Tu Viernes es de una versión anterior.\n\nEn Termux: cd ~/viernes && git pull --ff-only")
                        else -> fallo(error ?: "No encuentro a Viernes.\n\nÁbrelo en Termux con: viernes --chat\n\nToca aquí para reintentar.")
                    }
                }
            }
        }.start()
    }

    private fun fallo(texto: String) {
        cargada = false
        ChatService.viendoChat = false
        decir(texto)
    }

    private fun abrir(clave: String, id: String) {
        val conversacionValida = Regex("[0-9a-f]{16}").matches(id)
        if (!cargada) {
            val conversacion = if (conversacionValida) "&id=$id" else ""
            // La clave va detrás de #: no viaja en la petición y la página la quita de la dirección.
            // El número obliga a cargarla de nuevo: si solo cambia lo que va tras #, WebView no recarga.
            web.loadUrl(ChatCliente.BASE + "/?r=" + System.currentTimeMillis() + "#clave=" + clave + conversacion)
            cargada = true
        } else if (conversacionValida && intent.getBooleanExtra(DESDE_AVISO, false)) {
            web.evaluateJavascript("if (actual !== '$id') abrir('$id')", null)
        }
        intent.removeExtra(DESDE_AVISO)
        letrero.visibility = View.GONE
        web.visibility = View.VISIBLE
        if (!visible) return // se fue a otra app mientras conectaba: desde ahí no se puede abrir el micrófono
        ChatService.viendoChat = true
        CaraFlotanteService.ajustar()
        ChatService.iniciar(this)
        avisarSiFaltaModelo()
        if (!pedirPermisos()) EscuchaService.iniciarEnChat(this)
    }

    /** Pide una sola vez lo que falte para la notificación y para oír «viernes». true si mostró la pregunta. */
    private fun pedirPermisos(): Boolean {
        if (permisosPedidos) return false
        permisosPedidos = true
        val lista = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) lista.add(Manifest.permission.POST_NOTIFICATIONS)
        val faltan = lista.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (faltan.isEmpty()) return false
        requestPermissions(faltan.toTypedArray(), 2)
        return true
    }

    private fun avisarSiFaltaModelo() {
        if (!modeloAvisado && !ModeloVoz.instalado(this)) {
            Toast.makeText(
                this, "Para despertarme diciendo «viernes», descarga el modelo de voz en Viernes Escucha.", Toast.LENGTH_LONG
            ).show()
        }
        modeloAvisado = true
    }
}
