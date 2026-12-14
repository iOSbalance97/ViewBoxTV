package com.nuvio.tv.core.party

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random

/**
 * ViewBox «Ver juntos»: el aparato que crea la sesión hace de servidor para los demás por la wifi de casa.
 * Responde a las mismas llamadas que el servidor de Nuvio («watch_party_*») y reparte los avisos del canal
 * (pausa, saltos, quién está…), así el resto de la sesión en grupo de Nuvio funciona sin cambios. Es el mismo
 * código en la tele y en los móviles; el protocolo está en [JuntosProtocolo].
 */
internal class JuntosAnfitrion(
    private val ahoraMs: () -> Long,
    private val nombreAparato: String,
) {
    private class Miembro(
        val id: String,
        val deviceId: String,
        var nombre: String,
        var avatarUrl: String?,
        var avatarColor: String?,
    )

    private class Aviso(val indice: Long, val de: String?, val evento: String, val datos: JsonObject)

    private val mutex = Mutex()
    private val version = MutableStateFlow(0L)

    val partyId: String = idAleatorio()
    val codigo: String = codigoAleatorio()

    private val miembros = mutableListOf<Miembro>()
    private var anfitrionId: String? = null
    private var soloAnfitrion = false
    private var media: PartyMedia? = null
    private var playback: PartyPlayback? = null
    private var terminada = false
    private val avisos = ArrayDeque<Aviso>()
    private var siguienteAviso = 1L
    private val presencia = mutableMapOf<String, JsonObject>()
    private val vistoPorUltimaVez = mutableMapOf<String, Long>()
    private val mensajes = ArrayDeque<JsonObject>()
    private var siguienteMensaje = 1L

    /** La sesión la crea el propio anfitrión, sin pasar por la red. */
    suspend fun crear(identity: PartyIdentity, media: PartyMedia, playback: PartyPlayback?): PartySnapshot = mutex.withLock {
        this.media = media
        this.playback = playback
        val yo = Miembro(idAleatorio(), identity.deviceId, identity.displayName, identity.avatarUrl, identity.avatarColor)
        miembros += yo
        anfitrionId = yo.id
        instantanea(yo.id)
    }

    /** Lo que se ve al buscar sesiones en casa. */
    suspend fun info(): JsonObject = mutex.withLock {
        buildJsonObject {
            put("servicio", JuntosProtocolo.SERVICIO)
            put("version", JuntosProtocolo.VERSION)
            put("codigo", codigo)
            put("aparato", nombreAparato)
            put("anfitrion", miembros.firstOrNull { it.id == anfitrionId }?.nombre ?: nombreAparato)
            put("titulo", media?.title.orEmpty())
            put("miembros", miembros.size)
            put("terminada", terminada)
        }
    }

    /** Una llamada «watch_party_*», con los mismos parámetros y respuestas que el servidor de Nuvio. */
    suspend fun rpc(funcion: String, p: JsonObject): JsonElement {
        if (funcion == "watch_party_clock") return JsonPrimitive(ahoraMs())
        if (funcion == "watch_party_enabled") return JsonPrimitive(true)
        return mutex.withLock {
            if (terminada && funcion != "watch_party_preview") return@withLock error("party_ended")
            when (funcion) {
                "watch_party_preview" -> preview(p.texto("p_code"))
                "watch_party_join" -> unirse(p)
                "watch_party_heartbeat" -> conMiembro(p) { instantaneaJson(it.id) }
                "watch_party_update" -> conMiembro(p) { yo -> actualizar(yo, p) }
                "watch_party_leave" -> conMiembro(p) { yo -> salir(yo, "left") }
                "watch_party_end" -> conMiembro(p) { yo ->
                    if (yo.id != anfitrionId) return@conMiembro error("not_host")
                    terminar()
                    buildJsonObject { put("ok", true) }
                }
                "watch_party_set_host_only" -> conMiembro(p) { yo ->
                    if (yo.id != anfitrionId) return@conMiembro error("not_host")
                    soloAnfitrion = (p["p_host_only"] as? JsonPrimitive)?.booleanOrNull ?: soloAnfitrion
                    avisar(null, "control", buildJsonObject { put("host_only", soloAnfitrion) })
                    instantaneaJson(yo.id)
                }
                "watch_party_remove_member" -> conMiembro(p) { yo ->
                    if (yo.id != anfitrionId) return@conMiembro error("not_host")
                    miembros.firstOrNull { it.id == p.texto("p_member_id") }?.let { quitar(it, "removed") }
                    instantaneaJson(yo.id)
                }
                "watch_party_send_message" -> conMiembro(p) { yo -> mensaje(yo, p) }
                "watch_party_list_messages" -> conMiembro(p) { _ ->
                    val despues = (p["p_after"] as? JsonPrimitive)?.longOrNull ?: 0L
                    buildJsonObject {
                        put("messages", JsonArray(mensajes.filter { (it["id"] as JsonPrimitive).content.toLong() > despues }))
                    }
                }
                else -> error("unknown_function")
            }
        }
    }

    /** Un aviso del canal (estado, pausa, estado de cada uno…) que manda un miembro a los demás. */
    suspend fun enviar(miembroId: String, evento: String, datos: JsonObject) = mutex.withLock {
        if (miembros.none { it.id == miembroId }) return@withLock
        vistoPorUltimaVez[miembroId] = ahoraMs()
        avisar(miembroId, evento, datos)
    }

    /** Lo que cada miembro cuenta de sí mismo (cargando, listo, detrás…). */
    suspend fun presencia(miembroId: String, datos: JsonObject) = mutex.withLock {
        if (miembros.none { it.id == miembroId }) return@withLock
        vistoPorUltimaVez[miembroId] = ahoraMs()
        presencia[miembroId] = datos
        version.value = version.value + 1
    }

    /**
     * Los avisos posteriores a [desde] que no mandó [miembroId], y quién está conectado. Espera hasta [esperaMs]
     * si no hay nada nuevo, así los cambios llegan al momento sin preguntar sin parar.
     */
    suspend fun eventos(miembroId: String, desde: Long, esperaMs: Long): JsonObject {
        mutex.withLock {
            if (miembros.any { it.id == miembroId }) vistoPorUltimaVez[miembroId] = ahoraMs()
        }
        val hayAlgo = mutex.withLock { avisos.any { it.indice > desde && it.de != miembroId } || terminada }
        if (!hayAlgo && esperaMs > 0) {
            val inicial = version.value
            withTimeoutOrNull(esperaMs) { version.first { it != inicial } }
        }
        return mutex.withLock {
            caducarPresencia()
            if (miembros.any { it.id == miembroId }) vistoPorUltimaVez[miembroId] = ahoraMs()
            val nuevos = avisos.filter { it.indice > desde && it.de != miembroId }
            buildJsonObject {
                put("siguiente", (avisos.lastOrNull()?.indice ?: desde).coerceAtLeast(desde))
                put("miembro", miembros.any { it.id == miembroId })
                put("eventos", JsonArray(nuevos.map { a -> buildJsonObject { put("event", a.evento); put("payload", a.datos) } }))
                put("presencia", JsonObject(presencia.toMap()))
            }
        }
    }

    /** El anfitrión cierra la sesión (al salir él, se acaba para todos). */
    suspend fun cerrar() = mutex.withLock { if (!terminada) terminar() }

    // ── Llamadas ────────────────────────────────────────────────────────────────────────────

    private fun preview(code: String?): JsonElement {
        if (code == null || !code.equals(codigo, ignoreCase = true) || terminada) return error("party_not_found")
        val host = miembros.firstOrNull { it.id == anfitrionId }
        return buildJsonObject {
            media?.let { put("media", PartyApi.json.encodeToJsonElement(PartyMedia.serializer(), it)) }
            host?.let { put("host", PartyApi.json.encodeToJsonElement(PartyMember.serializer(), it.comoMiembro())) }
            put("members", miembros.size)
            put("max_members", MAX_MIEMBROS)
        }
    }

    private fun unirse(p: JsonObject): JsonElement {
        if (!p.texto("p_code").equals(codigo, ignoreCase = true)) return error("party_not_found")
        val deviceId = p.texto("p_device_id") ?: return error("invalid")
        val existente = miembros.firstOrNull { it.deviceId == deviceId }
        val yo = existente ?: run {
            if (miembros.size >= MAX_MIEMBROS) return error("party_full")
            Miembro(idAleatorio(), deviceId, "", null, null).also { miembros += it }
        }
        yo.nombre = p.texto("p_display_name")?.take(40)?.takeIf { it.isNotBlank() } ?: "ViewBox"
        yo.avatarUrl = p.texto("p_avatar_url")
        yo.avatarColor = p.texto("p_avatar_color")
        vistoPorUltimaVez[yo.id] = ahoraMs()
        if (existente == null) avisar(null, "member_joined", buildJsonObject { put("member_id", yo.id) })
        return instantaneaJson(yo.id)
    }

    private fun actualizar(yo: Miembro, p: JsonObject): JsonElement {
        if (soloAnfitrion && yo.id != anfitrionId) return instantaneaJson(yo.id)
        val nuevaMedia = p["p_media"]?.takeIf { it !is JsonNull }
            ?.let { runCatching { PartyApi.json.decodeFromJsonElement(PartyMedia.serializer(), it) }.getOrNull() }
        val nuevoPlayback = p["p_playback"]?.takeIf { it !is JsonNull }
            ?.let { runCatching { PartyApi.json.decodeFromJsonElement(PartyPlayback.serializer(), it) }.getOrNull() }
        if (nuevoPlayback != null && PartySync.isNewer(nuevoPlayback, playback)) playback = nuevoPlayback
        if (nuevaMedia != null && nuevaMedia.key != media?.key) {
            media = nuevaMedia
            avisar(yo.id, "media", buildJsonObject {
                put("media", PartyApi.json.encodeToJsonElement(PartyMedia.serializer(), nuevaMedia))
                put("playback", playback?.let { PartyApi.json.encodeToJsonElement(PartyPlayback.serializer(), it) } ?: JsonNull)
            })
        }
        return instantaneaJson(yo.id)
    }

    private fun salir(yo: Miembro, razon: String): JsonElement {
        if (yo.id == anfitrionId) {
            terminar()
        } else {
            quitar(yo, razon)
        }
        return buildJsonObject { put("ok", true) }
    }

    private fun quitar(miembro: Miembro, razon: String) {
        miembros.remove(miembro)
        presencia.remove(miembro.id)
        vistoPorUltimaVez.remove(miembro.id)
        avisar(null, "member_left", buildJsonObject {
            put("member_id", miembro.id)
            put("reason", razon)
            put("host_member_id", anfitrionId)
        })
    }

    private fun terminar() {
        terminada = true
        avisar(null, "ended", buildJsonObject { put("reason", "ended") })
    }

    private fun mensaje(yo: Miembro, p: JsonObject): JsonElement {
        val texto = p.texto("p_body")?.trim()?.take(500)?.takeIf { it.isNotEmpty() } ?: return error("invalid")
        val msg = buildJsonObject {
            put("id", siguienteMensaje++)
            put("member_id", yo.id)
            put("name", yo.nombre)
            yo.avatarUrl?.let { put("avatar_url", it) }
            yo.avatarColor?.let { put("avatar_color", it) }
            put("body", texto)
            p.texto("p_client_id")?.let { put("client_id", it) }
            put("sent_at", ahoraMs())
        }
        mensajes.addLast(msg)
        while (mensajes.size > 200) mensajes.removeFirst()
        avisar(null, "chat", msg)
        return buildJsonObject { put("message", msg) }
    }

    // ── Ayudas ──────────────────────────────────────────────────────────────────────────────

    private inline fun conMiembro(p: JsonObject, accion: (Miembro) -> JsonElement): JsonElement {
        if (p.texto("p_party_id") != partyId) return error("party_not_found")
        val deviceId = p.texto("p_device_id")
        val yo = miembros.firstOrNull { it.deviceId == deviceId } ?: return error("not_member")
        vistoPorUltimaVez[yo.id] = ahoraMs()
        return accion(yo)
    }

    private fun instantanea(miembroId: String): PartySnapshot = PartySnapshot(
        party = media?.let { m ->
            PartyInfo(
                id = partyId,
                code = codigo,
                hostMemberId = anfitrionId,
                hostOnly = soloAnfitrion,
                media = m,
                playback = playback,
                maxMembers = MAX_MIEMBROS,
            )
        },
        members = miembros.map { it.comoMiembro() },
        memberId = miembroId,
        serverTimeMs = ahoraMs(),
    )

    private fun instantaneaJson(miembroId: String): JsonElement =
        PartyApi.json.encodeToJsonElement(PartySnapshot.serializer(), instantanea(miembroId))

    private fun avisar(de: String?, evento: String, datos: JsonObject) {
        // El último «state» es el estado de la reproducción: también se guarda para quien llegue después.
        if (evento == "state") {
            runCatching { PartyApi.json.decodeFromJsonElement(PartyPlayback.serializer(), datos) }.getOrNull()
                ?.takeIf { PartySync.isNewer(it, playback) }
                ?.let { playback = it }
        }
        avisos.addLast(Aviso(siguienteAviso++, de, evento, datos))
        while (avisos.size > MAX_AVISOS) avisos.removeFirst()
        version.value = version.value + 1
    }

    /** Quien lleva un rato sin preguntar deja de contar como conectado (no deja la sesión). */
    private fun caducarPresencia() {
        val limite = ahoraMs() - PRESENCIA_CADUCA_MS
        val caducados = presencia.keys.filter { (vistoPorUltimaVez[it] ?: 0L) < limite && it != anfitrionId }
        caducados.forEach { presencia.remove(it) }
    }

    private fun Miembro.comoMiembro() = PartyMember(id = id, displayName = nombre, avatarUrl = avatarUrl, avatarColor = avatarColor)

    private fun error(codigo: String): JsonElement = buildJsonObject { put("error", codigo) }

    private fun JsonObject.texto(clave: String): String? = (this[clave] as? JsonPrimitive)?.contentOrNull

    companion object {
        const val MAX_MIEMBROS = 8
        private const val MAX_AVISOS = 500
        private const val PRESENCIA_CADUCA_MS = 25_000L

        fun idAleatorio(): String {
            val b = Random.nextBytes(16)
            return b.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
                .let { "${it.substring(0, 8)}-${it.substring(8, 12)}-${it.substring(12, 16)}-${it.substring(16, 20)}-${it.substring(20)}" }
        }

        fun codigoAleatorio(): String = (1..PARTY_CODE_LENGTH).map { PARTY_CODE_ALPHABET.random() }.joinToString("")
    }
}

/** El protocolo «Ver juntos» de ViewBox por la red de casa: rutas y puerto, iguales en todos los aparatos. */
internal object JuntosProtocolo {
    const val SERVICIO = "viewbox-juntos"
    const val VERSION = 1
    const val PUERTO = 8095
    val PUERTOS = listOf(8095, 8096, 8097)
    const val RUTA_INFO = "/juntos/info"
    const val RUTA_RPC = "/juntos/rpc/"
    const val RUTA_ENVIAR = "/juntos/canal/enviar"
    const val RUTA_PRESENCIA = "/juntos/canal/presencia"
    const val RUTA_EVENTOS = "/juntos/canal/eventos"
    const val RUTA_UNIRSE = "/unirse"
    const val ESPERA_EVENTOS_MS = 15_000L

    /** La página que abre el QR en el móvil: lleva a ViewBox con la dirección y el código. */
    fun paginaUnirse(base: String, codigo: String, titulo: String): String {
        val enlace = enlaceApp(base, codigo)
        val t = titulo.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<!DOCTYPE html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Ver juntos · ViewBox</title><style>body{font-family:-apple-system,system-ui,sans-serif;background:#141b26;color:#fff;text-align:center;padding:40px 20px}
a{display:inline-block;margin-top:24px;padding:16px 28px;border-radius:14px;background:#3b82f6;color:#fff;text-decoration:none;font-size:18px;font-weight:600}
p{color:#b8c2d0}</style></head><body><h1>Ver juntos</h1><p>$t</p><a href="$enlace">Abrir en ViewBox</a>
<p>Si no se abre, instala ViewBox en este aparato y vuelve a escanear el código.</p>
<script>setTimeout(function(){location.href="$enlace"},300)</script></body></html>"""
    }

    /** viewbox://juntos?h=192.168.1.20:8095&c=ABC123 */
    fun enlaceApp(base: String, codigo: String): String =
        "viewbox://juntos?h=" + base.removePrefix("http://").trimEnd('/') + "&c=" + codigo

    /** Lee un enlace viewbox://juntos o http://…/unirse?c=… y devuelve (dirección base, código). */
    fun leerEnlace(enlace: String): Pair<String, String>? {
        val e = enlace.trim()
        val consulta = e.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        return when {
            e.startsWith("viewbox://juntos", ignoreCase = true) -> {
                val h = consulta["h"]?.takeIf { it.isNotBlank() } ?: return null
                val c = consulta["c"]?.takeIf { it.isNotBlank() } ?: return null
                "http://$h" to c
            }
            e.startsWith("http://", ignoreCase = true) && e.contains(RUTA_UNIRSE) -> {
                val c = consulta["c"]?.takeIf { it.isNotBlank() } ?: return null
                e.substringBefore(RUTA_UNIRSE) to c
            }
            else -> null
        }
    }
}
