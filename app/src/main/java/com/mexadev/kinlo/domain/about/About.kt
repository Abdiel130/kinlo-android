// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.domain.about

// «Acerca de»: cómo es este celular para Kinlo y todo lo de terceros que viaja dentro del APK.

enum class ComponentKind { LIBRARY, FONT }

// Algo de terceros que va dentro del APK, con su licencia (expresión SPDX).
data class ThirdPartyComponent(
    val id: Int,
    val name: String,
    val version: String,
    val license: String,
    val kind: ComponentKind,
    val authors: String,
    val url: String,
)

// Datos de este celular tal como los ve Kinlo. Todo son datos: las palabras las pone la UI.
data class PhoneFacts(
    val model: String,
    val androidVersion: String,
    val sdk: Int,
    val appVersion: String,
    val protocol: Int,
    // Huella completa del celular en hex; así lo reconocen sus PCs.
    val fingerprint: String,
)

interface AboutRepository {
    fun phoneFacts(): PhoneFacts

    fun components(): List<ThirdPartyComponent>

    // Los textos de licencia de un componente, uno tras otro.
    fun licenseText(id: Int): String

    // La licencia de Kinlo, completa.
    fun ownLicense(): String
}

// Los componentes cuyo nombre o licencia contienen `query`, sin importar mayúsculas.
fun searchComponents(
    components: List<ThirdPartyComponent>,
    query: String,
): List<ThirdPartyComponent> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return components
    return components.filter {
        it.name.lowercase().contains(needle) || it.license.lowercase().contains(needle)
    }
}

// Huella en grupos de cuatro y en mayúsculas, para leerla y compararla a simple vista.
fun groupedFingerprint(hex: String): String = hex.uppercase().chunked(FINGERPRINT_GROUP)
    .joinToString(" ")

private const val FINGERPRINT_GROUP = 4

// Un renglón más corto que esto no viene de un corte manual: es un título o un dato.
private const val WRAPPED_LINE = 50
private const val MAX_MARKER = 5
private val LIST_MARKER = Regex("""^\(?(\d+|[a-z])[.)]$""")

// Une los renglones que el texto original cortó a mano (unos 72 caracteres), para que la
// pantalla los acomode a su ancho. Los títulos cortos, las listas y los párrafos se respetan:
// solo cambian saltos de línea por espacios, nunca el texto.
fun reflowLicense(text: String): String {
    val lines = text.lines()
    val out = StringBuilder(text.length)
    lines.forEachIndexed { index, line ->
        out.append(if (out.endsWith(" ")) line.trimStart() else line)
        val next = lines.getOrNull(index + 1) ?: return@forEachIndexed
        if (joinsNext(line, next)) {
            out.setLength(out.trimEnd().length)
            out.append(' ')
        } else {
            out.append('\n')
        }
    }
    return out.toString()
}

private fun joinsNext(line: String, next: String): Boolean = line.isNotBlank() &&
    next.isNotBlank() &&
    line.trimEnd().length >= WRAPPED_LINE &&
    !startsAnItem(next.trimStart())

// El renglón abre un elemento de lista («-», «*», «1.», «a)», «(b)»…), no sigue el anterior.
private fun startsAnItem(line: String): Boolean {
    if (line.startsWith("-") || line.startsWith("*") || line.startsWith("•")) return true
    val marker = line.substringBefore(' ')
    return marker.length <= MAX_MARKER && LIST_MARKER.matches(marker)
}
