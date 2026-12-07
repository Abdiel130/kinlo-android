// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.messages

import java.text.Normalizer
import java.util.Locale

// Por dónde se puede mandar un mensaje nuevo desde la PC.
enum class Channel(val id: String) {
    SMS("sms"),
    WHATSAPP("whatsapp"),
    WHATSAPP_BUSINESS("whatsapp_business"),
    TELEGRAM("telegram"),
    SIGNAL("signal"),
    ;

    companion object {
        fun of(id: String): Channel? = entries.firstOrNull { it.id == id }
    }
}

enum class NumberKind(val id: String) {
    MOBILE("mobile"),
    HOME("home"),
    WORK("work"),
    OTHER("other"),
}

data class ContactNumber(val number: String, val kind: NumberKind, val label: String? = null)

data class Contact(
    val id: String,
    val name: String,
    val starred: Boolean,
    val numbers: List<ContactNumber>,
    // Apps donde el contacto tiene cuenta (además del SMS, que vale para cualquier número).
    val channels: Set<Channel>,
)

// Cómo salió un mensaje.
sealed interface SendOutcome {
    // Salió sin tocar el celular.
    data object Sent : SendOutcome

    // El chat quedó listo en el celular; falta tocar «Enviar» allá.
    data object Opened : SendOutcome

    data class Failed(val error: SendError) : SendOutcome
}

enum class SendError {
    NO_ACCESS,
    NOT_FOUND,
    CANNOT_REPLY,
    UNAVAILABLE,
    FAILED,
}

// Un chat que se puede responder desde una notificación.
data class Conversation(val app: String, val title: String, val shortcutId: String? = null)

object PhoneDigits {
    // Los dígitos que identifican un número sin importar el formato ni la lada: los últimos 10.
    private const val SIGNIFICANT = 10

    // Menos que esto no alcanza para decir que dos números son el mismo.
    private const val MINIMUM = 7

    fun of(text: String): String = text.filter(Char::isDigit)

    fun tail(number: String): String? = of(number).takeLast(SIGNIFICANT).takeIf {
        it.length >= MINIMUM
    }

    // El identificador de un chat (por ejemplo, `5215512345678@s.whatsapp.net`) es de este número.
    fun matches(id: String, number: String): Boolean {
        val tail = tail(number) ?: return false
        return of(id).endsWith(tail)
    }
}

object Names {
    // Igual sin importar mayúsculas, acentos ni espacios de sobra.
    fun same(a: String, b: String): Boolean = normal(a) == normal(b) && normal(a).isNotEmpty()

    private fun normal(text: String): String =
        Normalizer.normalize(text.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
            .replace(Regex("\\s+"), " ")
}

// Los chats recientes que se pueden responder sin abrir nada en el celular, con su forma de
// responder (`T`, en Android un PendingIntent con su RemoteInput). Vive solo en memoria y guarda
// los más recientes: al mandar un mensaje nuevo, si el contacto tiene un chat aquí, sale directo.
class ReplyBook<T>(private val capacity: Int = CAPACITY) {
    private val entries = object : LinkedHashMap<String, Pair<Conversation, T>>(
        capacity,
        LOAD_FACTOR,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Pair<Conversation, T>>,
        ) = size > capacity
    }

    @Synchronized
    fun remember(conversation: Conversation, handle: T) {
        entries[idOf(conversation)] = conversation to handle
    }

    // El chat de ese contacto en esa app: por su número si la app lo deja ver, o por su nombre.
    @Synchronized
    fun find(app: String, number: String?, name: String?): T? {
        val candidates = entries.values.reversed().filter { it.first.app == app }
        val byNumber = number?.let { n ->
            candidates.firstOrNull { (conversation, _) ->
                conversation.shortcutId?.let { PhoneDigits.matches(it, n) } == true
            }
        }
        val byName = name?.let { n -> candidates.firstOrNull { Names.same(it.first.title, n) } }
        return (byNumber ?: byName)?.second
    }

    @Synchronized
    fun apps(number: String?, name: String?, among: Collection<String>): Set<String> =
        among.filter { find(it, number, name) != null }.toSet()

    private fun idOf(conversation: Conversation) =
        "${conversation.app}|${conversation.shortcutId ?: conversation.title}"

    private companion object {
        const val CAPACITY = 100
        const val LOAD_FACTOR = 0.75f
    }
}

// El color de acento de un ícono: el promedio de sus pixeles con color, sin grises ni
// transparencias. Así WhatsApp sale verde y Telegram azul aunque la app no declare su color.
object Tints {
    private const val ALPHA_SHIFT = 24
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val BYTE = 0xFF
    private const val MIN_ALPHA = 160
    private const val MIN_CHROMA = 60
    private const val MIN_SAMPLES = 8
    private const val RGB = 0xFFFFFF
    private const val HEX = 16
    private const val HEX_DIGITS = 6

    fun dominant(argb: IntArray): Int? {
        var red = 0L
        var green = 0L
        var blue = 0L
        var weight = 0L
        var count = 0
        for (pixel in argb) {
            val a = (pixel ushr ALPHA_SHIFT) and BYTE
            val r = (pixel ushr RED_SHIFT) and BYTE
            val g = (pixel ushr GREEN_SHIFT) and BYTE
            val b = pixel and BYTE
            val chroma = maxOf(r, g, b) - minOf(r, g, b)
            if (a < MIN_ALPHA || chroma < MIN_CHROMA) continue
            red += r.toLong() * chroma
            green += g.toLong() * chroma
            blue += b.toLong() * chroma
            weight += chroma
            count += 1
        }
        if (count < MIN_SAMPLES || weight == 0L) return null
        val r = (red / weight).toInt()
        val g = (green / weight).toInt()
        val b = (blue / weight).toInt()
        return (BYTE shl ALPHA_SHIFT) or (r shl RED_SHIFT) or (g shl GREEN_SHIFT) or b
    }

    fun hex(argb: Int): String =
        "#" + (argb and RGB).toString(HEX).padStart(HEX_DIGITS, '0').uppercase(Locale.ROOT)
}
