// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mexadev.kinlo.domain.about.AboutRepository
import com.mexadev.kinlo.domain.about.ComponentKind
import com.mexadev.kinlo.domain.about.PhoneFacts
import com.mexadev.kinlo.domain.about.ThirdPartyComponent
import com.mexadev.kinlo.domain.about.reflowLicense
import com.mexadev.kinlo.domain.about.searchComponents
import com.mexadev.kinlo.domain.link.LinkRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AboutTab { PHONE, CREDITS, LICENSES }

// Lo que se está leyendo en la pestaña de licencias: un componente o la licencia de Kinlo.
data class Reading(
    val name: String,
    val version: String,
    val license: String,
    // null: es Kinlo.
    val kind: ComponentKind?,
    val authors: String,
    val url: String,
    val text: String,
)

data class AboutUiState(
    val facts: PhoneFacts? = null,
    val pcCount: Int = 0,
    val networkName: String? = null,
    val tab: AboutTab = AboutTab.PHONE,
    val query: String = "",
    // Ya filtrados por la búsqueda.
    val components: List<ThirdPartyComponent> = emptyList(),
    val total: Int = 0,
    val reading: Reading? = null,
)

private data class Local(
    val facts: PhoneFacts? = null,
    val all: List<ThirdPartyComponent> = emptyList(),
    val tab: AboutTab = AboutTab.PHONE,
    val query: String = "",
    val reading: Reading? = null,
)

class AboutViewModel(
    private val about: AboutRepository,
    links: LinkRepository,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val local = MutableStateFlow(Local())

    val uiState: StateFlow<AboutUiState> = combine(local, links.overview) { local, overview ->
        AboutUiState(
            facts = local.facts,
            pcCount = overview.pcs.size,
            networkName = overview.network?.ssid,
            tab = local.tab,
            query = local.query,
            components = searchComponents(local.all, local.query),
            total = local.all.size,
            reading = local.reading,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = AboutUiState(),
    )

    // Al abrir: los datos del celular se leen de nuevo; el listado, solo la primera vez.
    fun onOpen() {
        viewModelScope.launch {
            val facts = withContext(io) { about.phoneFacts() }
            val all = local.value.all.ifEmpty { withContext(io) { about.components() } }
            local.update { it.copy(facts = facts, all = all) }
        }
    }

    fun onTab(tab: AboutTab) = local.update { it.copy(tab = tab, reading = null) }

    fun onQuery(query: String) = local.update { it.copy(query = query) }

    fun onRead(component: ThirdPartyComponent) {
        viewModelScope.launch {
            val text = withContext(io) { reflowLicense(about.licenseText(component.id)) }
            local.update {
                it.copy(
                    reading = Reading(
                        name = component.name,
                        version = component.version,
                        license = component.license,
                        kind = component.kind,
                        authors = component.authors,
                        url = component.url,
                        text = text,
                    ),
                )
            }
        }
    }

    // La licencia de Kinlo, desde el aviso legal o desde el listado.
    fun onReadOwn(name: String, author: String, url: String) {
        viewModelScope.launch {
            val text = withContext(io) { reflowLicense(about.ownLicense()) }
            local.update {
                it.copy(
                    tab = AboutTab.LICENSES,
                    reading = Reading(
                        name = name,
                        version = local.value.facts?.appVersion.orEmpty(),
                        license = OWN_LICENSE,
                        kind = null,
                        authors = author,
                        url = url,
                        text = text,
                    ),
                )
            }
        }
    }

    // Regresa del texto al listado. Devuelve false si no había nada que cerrar.
    fun onBackFromReading(): Boolean {
        if (local.value.reading == null) return false
        local.update { it.copy(reading = null) }
        return true
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val OWN_LICENSE = "GPL-3.0-only"
    }
}
