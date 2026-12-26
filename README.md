# Viernes Escucha

App de Android que escucha el micrófono con muy poco trabajo, detecta **dos aplausos**
y, solo después, oye durante 5 segundos si dices **«viernes»**. Si lo oye, le pide a Termux
que arranque Viernes (`~/viernes/viernes.py`) y se pausa hasta que Viernes termine.

- Detección de aplausos: mide el volumen (sin reconocimiento de voz, casi sin gasto).
- Palabra «viernes»: [Vosk](https://alphacephei.com/vosk/) con el modelo pequeño en español, sin conexión.
  Solo se ejecuta unos segundos después de los aplausos.
- Horario: de 7:00 a 14:00 por defecto (se cambia en la app). Android no deja arrancar un servicio
  de micrófono desde segundo plano, así que cada mañana hay que tocar «Iniciar en horario».
- Sin modelo de voz instalado funciona en modo de prueba: dos aplausos lanzan Viernes directamente.

## Chat de Viernes

Con `viernes` o `viernes --chat` en marcha (o con el botón **Abrir el chat**, que lo arranca en Termux) la app muestra
el chat y deja una notificación en la barra:

- **Responder** escribe a Viernes sin salir de lo que estés haciendo.
- **Activar voz / Quitar voz** decide si lee sus respuestas en voz alta.
- **Deja de oírme** aparece mientras te escucha: al tocarlo queda en espera. Al oír «viernes» suena un pitido, dice
  «De vuelta, jefe» y vuelve a escucharte. **Escúchame** aparece en espera y hace lo mismo sin tener que decirlo.
  Arriba se lee cómo está ahora: «Te escucho…» o «En espera: di «viernes»».
- **Detener acción** aparece mientras trabaja, aquí y junto al orbe. Decir «viernes» también lo detiene en seco.
- **Permitir / Rechazar** aparecen cuando Viernes quiere borrar algo.

En espera solo reconoce cuando hay sonido, pero el micrófono sigue abierto y gasta algo más de batería. Para soltarlo,
quita en la app la casilla «Con el chat abierto, esperar la palabra «viernes»».

Necesita la app vinculada con **Vincular pantalla con Termux**. La notificación se quita sola al cerrar el chat.

## Instalar

1. En GitHub, pestaña **Actions**: la compilación corre sola al subir cambios. Cuando termine,
   en **Releases** descarga `app-debug.apk` e instálalo (permite instalar apps desconocidas).
   Para las siguientes versiones, mira [Actualizar y firma](#actualizar-y-firma).
2. En Termux: `mkdir -p ~/.termux && echo "allow-external-apps=true" >> ~/.termux/termux.properties && termux-reload-settings`
3. En los ajustes de Android: Termux → «Mostrar sobre otras apps» activado.
4. Abre la app: **Dar permisos**, **Descargar modelo de voz**, **Probar enlace con Termux**.
5. **Probar 30 minutos** y aplaude dos veces; la pantalla muestra el volumen y los aplausos detectados.

## Actualizar y firma

Android solo instala una versión encima de otra si las dos llevan **la misma firma**. Antes cada compilación
salía con una firma distinta y había que desinstalar. Ahora GitHub firma siempre con una clave tuya, guardada en
los secretos del repositorio, y el número de versión sube solo.

- **Para actualizar:** descarga el `app-debug.apk` más nuevo de **Releases** y ábrelo. Se conservan los permisos,
  el modelo de voz y el enlace con Termux.
- **La primera vez** con la firma nueva hay que desinstalar la versión vieja y configurar todo; será la última.
- **Sin los secretos** la app se compila igual, pero con una firma distinta cada vez, como antes.

### Preparar la clave (una sola vez, en el PC)

El repositorio es público: no subas aquí el archivo ni la contraseña, ni los pegues en un chat.

1. Abre **PowerShell** y crea una carpeta para la clave:

   ```powershell
   mkdir "$HOME\Documents\viernes-firma"
   ```

2. Crea la clave. Pide una contraseña dos veces y no se ve mientras escribes. Usa al menos 12 letras y números,
   sin espacios, acentos ni ñ:

   ```powershell
   keytool -genkeypair -keystore "$HOME\Documents\viernes-firma\viernes.jks" -alias viernes -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Viernes Escucha"
   ```

3. **Guarda una copia** de `viernes.jks` fuera del PC (una memoria USB o tu nube privada) y apunta la contraseña
   en tu gestor de contraseñas. GitHub no deja volver a ver los secretos: si pierdes el archivo o la contraseña,
   habrá que crear otra clave y desinstalar una vez más.

4. Copia la clave, convertida en texto, al portapapeles (no se ve nada en pantalla, es normal):

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\Documents\viernes-firma\viernes.jks")) | Set-Clipboard
   ```

5. En GitHub, dentro de este repositorio: **Settings → Secrets and variables → Actions → New repository secret**.
   Crea estos dos, con el nombre exacto:

   | Name | Secret |
   |---|---|
   | `VIERNES_KEYSTORE_BASE64` | pega el texto del paso 4 (Ctrl+V) |
   | `VIERNES_KEYSTORE_PASSWORD` | la contraseña del paso 2 |

   Después copia cualquier otra cosa, para que la clave no se quede en el portapapeles.

6. La siguiente compilación ya sale firmada. Para lanzar una a mano: **Actions → Compilar APK → Run workflow**.

Para comprobarlo, abre dos compilaciones en **Actions** y mira el paso **Mostrar la firma**: la línea
`certificate SHA-256 digest` debe ser idéntica en las dos (ese dato es público, no es la clave).

## Límites de esta primera versión

- Viernes usa el micrófono a través de Termux:API, que Android solo permite con Termux visible:
  el celular debe estar desbloqueado y con la pantalla encendida cuando se activa.
- Con el celular bloqueado, la siguiente versión tendría que grabar la orden desde esta app.
- Los umbrales de aplauso están en `DetectorAplausos.kt` (`picoMinimo`, `factorRuido`).
