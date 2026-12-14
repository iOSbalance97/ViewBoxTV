package com.nuvio.tv.core.party

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * ViewBox: el canal de la sesión «Ver juntos» por la wifi de casa, en lugar del de Nuvio. Pregunta al anfitrión
 * por los avisos nuevos (la pregunta espera hasta que haya algo, así llegan al momento) y compara quién está
 * conectado con la vez anterior para avisar de quién entra y quién se va.
 */
internal class PartyChannel(
    private val partyId: String,
    private val memberId: String,
) {
    private var job: Job? = null
    private var conectado = false
    private var presenciaAnterior: Map<String, JsonObject> = emptyMap()

    val isConnected: Boolean
        get() = conectado

    suspend fun open(
        scope: CoroutineScope,
        onMessage: (String, JsonObject) -> Unit,
        onPresence: (joins: Map<String, JsonObject>, leaves: Map<String, JsonObject>) -> Unit,
        onConnected: (Boolean) -> Unit,
    ) {
        job?.cancel()
        job = scope.launch {
            var desde = 0L
            var primera = true
            var fallos = 0
            while (isActive) {
                try {
                    val respuesta = JuntosRed.eventos(memberId, desde)
                    fallos = 0
                    if ((respuesta["miembro"] as? JsonPrimitive)?.booleanOrNull == false && !primera) {
                        // Ya no está en la sesión (le han quitado o se ha acabado): que el repositorio lo resuelva.
                        onMessage("member_left", JsonObject(mapOf(
                            "member_id" to JsonPrimitive(memberId),
                            "reason" to JsonPrimitive("removed"),
                        )))
                    }
                    if (!conectado) {
                        conectado = true
                        onConnected(true)
                    }
                    val siguiente = (respuesta["siguiente"] as? JsonPrimitive)?.longOrNull ?: desde
                    // La primera vez solo se toma la posición: lo de antes de entrar ya está en la instantánea.
                    if (!primera) {
                        (respuesta["eventos"] as? JsonArray)?.forEach { e ->
                            val o = e as? JsonObject ?: return@forEach
                            val evento = (o["event"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                            val datos = o["payload"] as? JsonObject ?: JsonObject(emptyMap())
                            onMessage(evento, datos)
                        }
                    }
                    desde = siguiente
                    primera = false
                    val presencia = (respuesta["presencia"] as? JsonObject)
                        ?.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }
                        ?.toMap()
                        ?.filterKeys { it != memberId }
                        .orEmpty()
                    val entran = presencia.filter { (k, v) -> presenciaAnterior[k] != v }
                    val salen = presenciaAnterior.filterKeys { it !in presencia }
                    presenciaAnterior = presencia
                    if (entran.isNotEmpty() || salen.isNotEmpty()) onPresence(entran, salen)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    fallos++
                    if (conectado && fallos >= 2) {
                        conectado = false
                        onConnected(false)
                    }
                    Log.w("Juntos", "Sin respuesta del anfitrión ($fallos)", e)
                    delay((1_000L * fallos).coerceAtMost(5_000L))
                }
            }
        }
    }

    suspend fun send(event: String, payload: JsonObject) {
        if (!conectado) return
        JuntosRed.enviar(memberId, event, payload)
    }

    suspend fun track(payload: JsonObject) {
        JuntosRed.presencia(memberId, payload)
    }

    fun close() {
        job?.cancel()
        job = null
        conectado = false
        presenciaAnterior = emptyMap()
        JuntosRed.cerrarSesion(partyId)
    }
}
