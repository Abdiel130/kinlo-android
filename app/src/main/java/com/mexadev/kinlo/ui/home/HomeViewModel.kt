// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mexadev.kinlo.domain.link.LinkOverview
import com.mexadev.kinlo.domain.link.LinkRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
    val overview: LinkOverview = LinkOverview(),
    // La PC cuyos ajustes están abiertos. Con una sola PC, siempre esa.
    val expanded: String? = null,
    // La PC que espera el segundo toque para olvidarse.
    val confirmingForget: String? = null,
)

class HomeViewModel(private val links: LinkRepository) : ViewModel() {
    private val chosen = MutableStateFlow<String?>(null)
    private val confirming = MutableStateFlow<String?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        links.overview,
        chosen,
        confirming,
    ) { overview, chosen, confirming ->
        val single = overview.pcs.singleOrNull()?.pc?.fingerprint
        HomeUiState(overview, single ?: chosen, confirming)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = HomeUiState(links.overview.value),
    )

    fun onToggle(fingerprint: String) {
        confirming.value = null
        chosen.value = if (chosen.value == fingerprint) null else fingerprint
    }

    fun onAutoReconnect(fingerprint: String, enabled: Boolean) =
        links.setAutoReconnect(fingerprint, enabled)

    fun onAllowCurrentNetwork(fingerprint: String) = links.allowCurrentNetwork(fingerprint)

    fun onRemoveNetwork(fingerprint: String, ssid: String) = links.removeNetwork(fingerprint, ssid)

    fun onPinAccessPoint(fingerprint: String, ssid: String, pinned: Boolean) =
        links.pinAccessPoint(fingerprint, ssid, pinned)

    fun onForget(fingerprint: String) {
        if (confirming.value != fingerprint) {
            confirming.value = fingerprint
            return
        }
        confirming.value = null
        links.forget(fingerprint)
    }

    // Volvió de conceder un permiso o de encender algo.
    fun onEnvironmentChanged() = links.refreshEnvironment()

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
