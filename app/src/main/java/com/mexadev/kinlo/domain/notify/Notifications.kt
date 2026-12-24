// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.notify

// Tipo de adjunto visual en una notificación o mensaje.
enum class MediaKind {
    IMAGE,
    STICKER,
}

// Referencia ligera a una imagen o sticker que vive en la caché temporal del celular.
data class MediaRef(
    val id: String,
    val kind: MediaKind,
    val width: Int,
    val height: Int,
)

// Formato en el que viajan los bytes del adjunto.
enum class MediaFormat {
    JPEG,
    PNG,
}

// Bytes ya comprimidos de un adjunto, listos para entregarse bajo demanda.
class NotificationMedia(
    val id: String,
    val format: MediaFormat,
    val bytes: ByteArray,
)

// Un mensaje dentro de un chat, tal como lo cuenta la notificación.
data class ChatMessage(
    val sender: String,
    val text: String,
    val atMillis: Long,
    val me: Boolean,
    val media: MediaRef? = null,
)

// Una notificación del celular, ya leída de Android.
data class PhoneNotification(
    val key: String,
    val app: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    // Es un chat (estilo mensajería).
    val conversation: Boolean = false,
    val canReply: Boolean = false,
    // Grupo de Android y si es su resumen.
    val group: String? = null,
    val summary: Boolean = false,
    // Las fijas (música, servicios, llamadas en curso) no se pueden descartar.
    val clearable: Boolean = true,
    // Android la avisaría con sonido o vibración (importancia y No molestar incluidos).
    val alerting: Boolean = true,
    // La app pidió avisar solo la primera vez que se publica.
    val onlyAlertOnce: Boolean = false,
    val messages: List<ChatMessage> = emptyList(),
    // Foto del remitente, PNG pequeño.
    val avatar: ByteArray? = null,
    // Imagen propia de la notificación (BigPictureStyle).
    val media: MediaRef? = null,
) {
    fun hasMedia(): Boolean = media != null || messages.any { it.media != null }

    fun mediaIds(): Set<String> = buildSet {
        media?.let { add(it.id) }
        messages.forEach { message -> message.media?.let { add(it.id) } }
    }

    // El avatar no cuenta para comparar: dos lecturas de la misma foto dan bytes distintos.
    override fun equals(other: Any?): Boolean =
        other is PhoneNotification && fields() == other.fields()

    override fun hashCode(): Int = fields().hashCode()

    private fun fields() = listOf(
        key, app, title, text, postedAt, conversation, canReply, group, summary, clearable,
        alerting, onlyAlertOnce, messages, media,
    )
}

// Qué hacer con un cambio en las notificaciones del celular.
sealed interface FeedChange {
    data class Posted(val item: PhoneNotification, val alert: Boolean) : FeedChange

    data class Removed(val keys: List<String>) : FeedChange
}

// Las notificaciones que se comparten con las PCs y cómo cambian. No sabe nada de Android: recibe
// lo que publica el sistema y decide qué ven las PCs.
//
// Reglas: solo las que se pueden descartar, nunca las de Kinlo, y un resumen de grupo solo si
// está solo (si tiene hijas, lo que importa son ellas).
class NotificationBook(private val ownPackage: String) {
    // Todo lo publicado que se puede compartir, incluidos resúmenes ocultos.
    private val all = LinkedHashMap<String, PhoneNotification>()

    // Lo que las PCs ven ahora mismo.
    private val shown = LinkedHashSet<String>()

    // Reemplaza todo con lo que Android tiene activo. No avisa nada: es una foto.
    fun reset(active: List<PhoneNotification>) {
        all.clear()
        shown.clear()
        active.filter(::shareable).forEach { all[it.key] = it }
        all.values.filter(::visible).forEach { shown += it.key }
    }

    // Lo visible, de la más reciente a la más vieja.
    fun snapshot(limit: Int = SNAPSHOT_LIMIT): List<PhoneNotification> =
        shown.mapNotNull(all::get).sortedByDescending { it.postedAt }.take(limit)

    fun get(key: String): PhoneNotification? = all[key]?.takeIf { it.key in shown }

    // Ids de adjuntos referenciados por alguna notificación viva, para podar la caché en RAM.
    fun activeMediaIds(): Set<String> = buildSet {
        all.values.forEach { addAll(it.mediaIds()) }
    }

    fun posted(item: PhoneNotification): List<FeedChange> {
        if (!shareable(item)) return removed(item.key)
        val before = all[item.key]
        all[item.key] = item
        val changes = mutableListOf<FeedChange>()
        // Llega una hija: su resumen deja de mostrarse.
        if (!item.summary) changes += hideSummaryOf(item.group)
        if (!visible(item)) return changes
        if (before == item && item.key in shown) return changes
        shown += item.key
        changes += FeedChange.Posted(item, alerts(item, before))
        return changes
    }

    fun removed(key: String): List<FeedChange> {
        val item = all.remove(key) ?: return emptyList()
        val changes = mutableListOf<FeedChange>()
        if (shown.remove(key)) changes += FeedChange.Removed(listOf(key))
        // Si era la última hija, el resumen vuelve a contar.
        if (!item.summary) changes += showLoneSummaryOf(item.group)
        return changes
    }

    private fun shareable(item: PhoneNotification) =
        item.clearable && item.app != ownPackage &&
            (item.title.isNotBlank() || item.text.isNotBlank() || item.hasMedia())

    private fun visible(item: PhoneNotification): Boolean {
        if (!item.summary) return true
        val group = item.group ?: return true
        return all.values.none { !it.summary && it.group == group }
    }

    private fun alerts(item: PhoneNotification, before: PhoneNotification?): Boolean = when {
        !item.alerting -> false
        before == null -> true
        item.onlyAlertOnce -> false
        // Una actualización sin nada nuevo (progreso, cambio de acciones) no vuelve a sonar.
        else -> item.postedAt != before.postedAt
    }

    private fun hideSummaryOf(group: String?): List<FeedChange> {
        group ?: return emptyList()
        val summaries = shown.filter { all[it]?.let { n -> n.summary && n.group == group } == true }
        shown.removeAll(summaries.toSet())
        return if (summaries.isEmpty()) emptyList() else listOf(FeedChange.Removed(summaries))
    }

    private fun showLoneSummaryOf(group: String?): List<FeedChange> {
        group ?: return emptyList()
        val summary = all.values.firstOrNull { it.summary && it.group == group }
            ?: return emptyList()
        if (!visible(summary) || summary.key in shown) return emptyList()
        shown += summary.key
        return listOf(FeedChange.Posted(summary, alert = false))
    }

    companion object {
        // Lo que se manda como mucho en la foto completa.
        const val SNAPSHOT_LIMIT = 40
    }
}
