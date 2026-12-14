package com.nuvio.tv.core.party

import android.content.Context
import android.os.Build
import android.util.Log
import com.nuvio.tv.core.server.DeviceIpAddress
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Una sesión abierta en otro aparato de casa, encontrada al buscar. */
data class JuntosSesionEncontrada(
    val base: String,
    val codigo: String,
    val anfitrion: String,
    val aparato: String,
    val titulo: String,
    val miembros: Int,
)

/**
 * ViewBox «Ver juntos» en la tele: si esta tele crea la sesión, hace de servidor ([JuntosAnfitrion]) en el
 * puerto 8095; si se une a otra, le habla por la wifi. [PartyApi] y [PartyChannel] pasan siempre por aquí.
 */
object JuntosRed {
    private const val TAG = "Juntos"

    @Volatile
    private var contexto: Context? = null

    @Volatile
    internal var anfitrion: JuntosAnfitrion? = null
        private set

    @Volatile
    private var servidor: Servidor? = null

    /** La dirección del aparato anfitrión cuando esta tele es invitada (http://ip:puerto). */
    @Volatile
    private var base: String? = null

    private val pistas = mutableMapOf<String, String>()

    private val json = Json { ignoreUnknownKeys = true }
    private val fondo = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tipoJson = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(JuntosProtocolo.ESPERA_EVENTOS_MS + 10_000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val httpBusqueda: OkHttpClient by lazy {
        http.newBuilder()
            .connectTimeout(700, TimeUnit.MILLISECONDS)
            .readTimeout(1200, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun iniciar(context: Context) {
        contexto = context.applicationContext
    }

    val esAnfitrion: Boolean get() = anfitrion != null

    /** Recordar dónde está la sesión de un código (del QR o de la búsqueda) para no tener que buscarla. */
    fun pista(codigo: String, base: String) {
        synchronized(pistas) { pistas[normalizePartyCode(codigo)] = base.trimEnd('/') }
    }

    /** El QR que enseña el anfitrión: una página que abre ViewBox en el móvil con la dirección y el código. */
    fun enlaceInvitacion(codigo: String): String {
        val b = if (esAnfitrion) miBase() else base
        return if (b != null) "$b${JuntosProtocolo.RUTA_UNIRSE}?c=$codigo" else "viewbox://juntos?c=$codigo"
    }

    // ── Crear y unirse ──────────────────────────────────────────────────────────────────────

    internal suspend fun crear(identity: PartyIdentity, media: PartyMedia, playback: PartyPlayback?): PartySnapshot =
        withContext(Dispatchers.IO) {
            dejarDeSerAnfitrion()
            base = null
            val nuevo = JuntosAnfitrion(ahoraMs = System::currentTimeMillis, nombreAparato = nombreAparato())
            val srv = Servidor.arrancar(nuevo) ?: error("No se pudo abrir el puerto de Ver juntos")
            anfitrion = nuevo
            servidor = srv
            Log.i(TAG, "Sesión ${nuevo.codigo} abierta en ${miBase()}")
            nuevo.crear(identity, media, playback)
        }

    /** Una llamada «watch_party_*»: a esta tele si es la anfitriona; si no, a la que lo sea. */
    internal suspend fun rpc(funcion: String, params: JsonObject): String = withContext(Dispatchers.IO) {
        val codigo = (params["p_code"] as? JsonPrimitive)?.contentOrNull
        if (codigo != null && (funcion == "watch_party_join" || funcion == "watch_party_preview")) {
            val propio = anfitrion?.takeIf { it.codigo.equals(normalizePartyCode(codigo), ignoreCase = true) }
            if (propio == null) {
                // Unirse a otro aparato: esta tele deja de ser anfitriona y busca la sesión en casa.
                val destino = resolver(normalizePartyCode(codigo))
                    ?: return@withContext """{"error":"party_not_found"}"""
                if (funcion == "watch_party_join") {
                    dejarDeSerAnfitrion()
                    base = destino
                }
                return@withContext post(destino + JuntosProtocolo.RUTA_RPC + funcion, params.toString())
            }
        }
        anfitrion?.let { return@withContext it.rpc(funcion, params).toString() }
        val destino = base ?: return@withContext """{"error":"party_not_found"}"""
        post(destino + JuntosProtocolo.RUTA_RPC + funcion, params.toString())
    }

    // ── El canal (avisos y quién está) ──────────────────────────────────────────────────────

    internal suspend fun enviar(miembroId: String, evento: String, datos: JsonObject) = withContext(Dispatchers.IO) {
        anfitrion?.let { return@withContext it.enviar(miembroId, evento, datos) }
        val destino = base ?: return@withContext
        post(destino + JuntosProtocolo.RUTA_ENVIAR, buildJsonObject {
            put("member_id", miembroId)
            put("event", evento)
            put("payload", datos)
        }.toString())
    }

    internal suspend fun presencia(miembroId: String, datos: JsonObject) = withContext(Dispatchers.IO) {
        anfitrion?.let { return@withContext it.presencia(miembroId, datos) }
        val destino = base ?: return@withContext
        post(destino + JuntosProtocolo.RUTA_PRESENCIA, buildJsonObject {
            put("member_id", miembroId)
            put("payload", datos)
        }.toString())
    }

    internal suspend fun eventos(miembroId: String, desde: Long): JsonObject = withContext(Dispatchers.IO) {
        anfitrion?.let { return@withContext it.eventos(miembroId, desde, JuntosProtocolo.ESPERA_EVENTOS_MS) }
        val destino = base ?: error("Sin sesión")
        val texto = get("$destino${JuntosProtocolo.RUTA_EVENTOS}?member_id=$miembroId&desde=$desde", http)
        json.parseToJsonElement(texto).jsonObject
    }

    /** Al acabar la sesión: si esta tele era la anfitriona, avisa a los demás y cierra el servidor al rato. */
    internal fun cerrarSesion(partyId: String) {
        val actual = anfitrion ?: return
        if (actual.partyId != partyId) return
        fondo.launch {
            actual.cerrar()
            // Unos segundos para que los invitados reciban que se ha acabado.
            delay(8_000)
            if (anfitrion === actual) dejarDeSerAnfitrion()
        }
    }

    // ── Buscar sesiones en casa ─────────────────────────────────────────────────────────────

    /** Las sesiones abiertas en la red de casa (pregunta a los aparatos de la misma red, en paralelo). */
    suspend fun buscar(): List<JuntosSesionEncontrada> = withContext(Dispatchers.IO) {
        val ip = miIp() ?: return@withContext emptyList()
        val prefijo = ip.substringBeforeLast('.')
        val limite = Semaphore(48)
        coroutineScope {
            (1..254).flatMap { n -> JuntosProtocolo.PUERTOS.map { puerto -> "http://$prefijo.$n:$puerto" } }
                .map { candidato ->
                    async {
                        limite.withPermit {
                            runCatching {
                                val info = json.parseToJsonElement(get(candidato + JuntosProtocolo.RUTA_INFO, httpBusqueda)).jsonObject
                                if (info.texto("servicio") != JuntosProtocolo.SERVICIO) return@runCatching null
                                if (info["terminada"]?.toString() == "true") return@runCatching null
                                JuntosSesionEncontrada(
                                    base = candidato,
                                    codigo = info.texto("codigo").orEmpty(),
                                    anfitrion = info.texto("anfitrion").orEmpty(),
                                    aparato = info.texto("aparato").orEmpty(),
                                    titulo = info.texto("titulo").orEmpty(),
                                    miembros = info.texto("miembros")?.toIntOrNull() ?: 0,
                                )
                            }.getOrNull()
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
                .filter { it.codigo != anfitrion?.codigo }
                .distinctBy { it.codigo }
        }.also { encontradas -> encontradas.forEach { pista(it.codigo, it.base) } }
    }

    private suspend fun resolver(codigo: String): String? {
        synchronized(pistas) { pistas[codigo] }?.let { conocida ->
            val sigue = runCatching {
                json.parseToJsonElement(get(conocida + JuntosProtocolo.RUTA_INFO, httpBusqueda)).jsonObject.texto("codigo")
            }.getOrNull()
            if (sigue.equals(codigo, ignoreCase = true)) return conocida
        }
        return buscar().firstOrNull { it.codigo.equals(codigo, ignoreCase = true) }?.base
    }

    // ── Ayudas ──────────────────────────────────────────────────────────────────────────────

    private fun dejarDeSerAnfitrion() {
        servidor?.let { runCatching { it.stop() } }
        servidor = null
        anfitrion = null
    }

    private fun miIp(): String? = contexto?.let { DeviceIpAddress.get(it) }

    private fun miBase(): String? {
        val ip = miIp() ?: return null
        val puerto = servidor?.listeningPort ?: JuntosProtocolo.PUERTO
        return "http://$ip:$puerto"
    }

    private fun nombreAparato(): String =
        listOfNotNull(Build.MANUFACTURER?.replaceFirstChar { it.uppercase() }, Build.MODEL)
            .joinToString(" ").ifBlank { "Tele" }

    private fun post(url: String, cuerpo: String): String {
        val peticion = Request.Builder().url(url).post(cuerpo.toRequestBody(tipoJson)).build()
        http.newCall(peticion).execute().use { r ->
            val texto = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("HTTP ${r.code}")
            return texto
        }
    }

    private fun get(url: String, cliente: OkHttpClient): String {
        cliente.newCall(Request.Builder().url(url).get().build()).execute().use { r ->
            val texto = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("HTTP ${r.code}")
            return texto
        }
    }

    private fun JsonObject.texto(clave: String): String? = (this[clave] as? JsonPrimitive)?.contentOrNull

    /** El servidor de la sesión en esta tele (NanoHTTPD, como el de «Administrar desde teléfono»). */
    private class Servidor(private val sesion: JuntosAnfitrion, puerto: Int) : NanoHTTPD(puerto) {

        override fun serve(session: IHTTPSession): Response = runCatching {
            val ruta = session.uri
            when {
                session.method == Method.GET && ruta == JuntosProtocolo.RUTA_INFO ->
                    jsonRespuesta(runBlocking { sesion.info() }.toString())
                session.method == Method.GET && ruta == JuntosProtocolo.RUTA_UNIRSE -> {
                    val titulo = runBlocking { sesion.info() }.let { (it["titulo"] as? JsonPrimitive)?.contentOrNull.orEmpty() }
                    val base = "http://" + (session.headers["host"] ?: "")
                    newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8",
                        JuntosProtocolo.paginaUnirse(base, sesion.codigo, titulo))
                }
                session.method == Method.POST && ruta.startsWith(JuntosProtocolo.RUTA_RPC) -> {
                    val funcion = ruta.removePrefix(JuntosProtocolo.RUTA_RPC)
                    val params = cuerpo(session)
                    jsonRespuesta(runBlocking { sesion.rpc(funcion, params) }.toString())
                }
                session.method == Method.POST && ruta == JuntosProtocolo.RUTA_ENVIAR -> {
                    val c = cuerpo(session)
                    val datos = c["payload"] as? JsonObject ?: JsonObject(emptyMap())
                    runBlocking { sesion.enviar(c.texto("member_id").orEmpty(), c.texto("event").orEmpty(), datos) }
                    jsonRespuesta("""{"ok":true}""")
                }
                session.method == Method.POST && ruta == JuntosProtocolo.RUTA_PRESENCIA -> {
                    val c = cuerpo(session)
                    val datos = c["payload"] as? JsonObject ?: JsonObject(emptyMap())
                    runBlocking { sesion.presencia(c.texto("member_id").orEmpty(), datos) }
                    jsonRespuesta("""{"ok":true}""")
                }
                session.method == Method.GET && ruta == JuntosProtocolo.RUTA_EVENTOS -> {
                    val miembro = session.parameters["member_id"]?.firstOrNull().orEmpty()
                    val desde = session.parameters["desde"]?.firstOrNull()?.toLongOrNull() ?: 0L
                    jsonRespuesta(runBlocking { sesion.eventos(miembro, desde, JuntosProtocolo.ESPERA_EVENTOS_MS) }.toString())
                }
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "")
            }
        }.getOrElse { error ->
            Log.w(TAG, "Petición de Ver juntos fallida", error)
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "")
        }

        private fun cuerpo(session: IHTTPSession): JsonObject {
            val archivos = HashMap<String, String>()
            session.parseBody(archivos)
            val texto = archivos["postData"].orEmpty().ifBlank { "{}" }
            return json.parseToJsonElement(texto).jsonObject
        }

        private fun jsonRespuesta(texto: String): Response =
            newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", texto)

        companion object {
            fun arrancar(sesion: JuntosAnfitrion): Servidor? {
                for (puerto in JuntosProtocolo.PUERTOS) {
                    try {
                        val s = Servidor(sesion, puerto)
                        // Sin límite de lectura: la espera de avisos dura hasta 15 s.
                        s.start(0, false)
                        return s
                    } catch (_: Exception) {
                        // Puerto ocupado: el siguiente.
                    }
                }
                return null
            }
        }
    }
}
