// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mexadev.kinlo.service.LinkService
import com.mexadev.kinlo.ui.KinloApp
import com.mexadev.kinlo.ui.about.AboutViewModel
import com.mexadev.kinlo.ui.components.ProvidePulse
import com.mexadev.kinlo.ui.home.HomeViewModel
import com.mexadev.kinlo.ui.pairing.PairingViewModel
import com.mexadev.kinlo.ui.theme.KinloTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val container get() = (application as KinloApplication).container

    private val pairingViewModel: PairingViewModel by viewModels {
        viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as KinloApplication).container
                PairingViewModel(
                    container.pairingRepository,
                    container.linkRepository,
                    container.thisDevice,
                )
            }
        }
    }

    private val homeViewModel: HomeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as KinloApplication).container
                HomeViewModel(container.linkRepository)
            }
        }
    }

    private val aboutViewModel: AboutViewModel by viewModels {
        viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as KinloApplication).container
                AboutViewModel(container.aboutRepository, container.linkRepository)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        keepLinkAlive()
        setContent {
            KinloTheme {
                ProvidePulse {
                    KinloApp(pairingViewModel, homeViewModel, aboutViewModel)
                }
            }
        }
    }

    // Con la app al frente Android sí deja iniciar el servicio: se hace en cuanto hay una PC
    // vinculada, para que el enlace siga al cerrar la app.
    private fun keepLinkAlive() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.linkRepository.overview
                    .map { it.pcs.isNotEmpty() }
                    .distinctUntilChanged()
                    .filter { it }
                    .collect { LinkService.start(this@MainActivity) }
            }
        }
    }
}
