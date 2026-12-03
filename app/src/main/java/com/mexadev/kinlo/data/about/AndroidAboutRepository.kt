// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.about

import android.content.Context
import android.os.Build
import com.mexadev.kinlo.data.link.protocol.Protocol
import com.mexadev.kinlo.domain.about.AboutRepository
import com.mexadev.kinlo.domain.about.ComponentKind
import com.mexadev.kinlo.domain.about.PhoneFacts
import com.mexadev.kinlo.domain.about.ThirdPartyComponent
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Nombre del listado dentro de assets. Lo genera scripts/third-party.py.
const val THIRD_PARTY_ASSET = "third_party.json"
private const val SEPARATOR = "\n\n────────────────────────────────────────\n\n"

@Serializable
data class ThirdPartyListing(
    @SerialName("inputs_sha256") val inputsSha256: String,
    @SerialName("own_license") val ownLicense: String,
    val components: List<ListedComponent>,
    val texts: List<String>,
)

@Serializable
data class ListedComponent(
    val name: String,
    val version: String,
    val license: String,
    val kind: String,
    val authors: String,
    val url: String,
    val texts: List<Int>,
)

private val json = Json { ignoreUnknownKeys = true }

fun parseThirdParty(raw: String): ThirdPartyListing = json.decodeFromString(raw)

// Lee el listado embebido una sola vez y los datos del celular cada vez que se piden.
class AndroidAboutRepository(
    private val context: Context,
    private val fingerprint: () -> String,
) : AboutRepository {

    private val listing: ThirdPartyListing by lazy {
        val raw = context.assets.open(THIRD_PARTY_ASSET).bufferedReader().use { it.readText() }
        parseThirdParty(raw)
    }

    override fun phoneFacts(): PhoneFacts = PhoneFacts(
        model = model(),
        androidVersion = Build.VERSION.RELEASE.orEmpty(),
        sdk = Build.VERSION.SDK_INT,
        appVersion = context.packageManager
            .getPackageInfo(context.packageName, 0).versionName.orEmpty(),
        protocol = Protocol.VERSION,
        fingerprint = fingerprint(),
    )

    override fun components(): List<ThirdPartyComponent> =
        listing.components.mapIndexed { index, component ->
            ThirdPartyComponent(
                id = index,
                name = component.name,
                version = component.version,
                license = component.license,
                kind = if (component.kind == "font") ComponentKind.FONT else ComponentKind.LIBRARY,
                authors = component.authors,
                url = component.url,
            )
        }

    override fun licenseText(id: Int): String {
        val component = listing.components.getOrNull(id) ?: return ""
        return component.texts.mapNotNull { listing.texts.getOrNull(it) }.joinToString(SEPARATOR)
    }

    override fun ownLicense(): String = listing.ownLicense

    // «Samsung SM-S938B»; si el modelo ya trae la marca, no se repite.
    private fun model(): String {
        val maker = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model".trim()
    }
}
