// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.home

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mexadev.kinlo.domain.link.BeaconState

// Lo que le falta al celular para que el enlace funcione completo. En orden de importancia.
enum class Requirement {
    // Sin ubicación, Android no dice el nombre del Wi-Fi: no hay redes permitidas.
    LOCATION,

    // Con la app cerrada, también hace falta «permitir todo el tiempo».
    BACKGROUND_LOCATION,

    // El permiso está, pero la ubicación del sistema está apagada.
    LOCATION_OFF,

    // Para ver el estado del enlace en la barra de notificaciones.
    NOTIFICATIONS,

    // Opcional: las notificaciones del celular en la PC, con respuesta.
    NOTIFICATION_ACCESS,

    // Opcional: escribirle a un contacto desde la PC.
    CONTACTS,
    SMS,

    // Opcional: la PC sabe que el celular está cerca.
    BLUETOOTH,
    BLUETOOTH_OFF,
}

class RequirementsState(
    val missing: List<Requirement>,
    val fix: (Requirement) -> Unit,
    // Segunda salida, para cuando Android se interpone (ajustes restringidos).
    val fixElsewhere: (Requirement) -> Unit = {},
)

// Revisa los requisitos cada vez que la app vuelve al frente y sabe cómo pedir cada uno.
@Composable
fun rememberRequirements(beacon: BeaconState, onChanged: () -> Unit): RequirementsState {
    val context = LocalContext.current
    var system by remember { mutableStateOf(systemMissing(context)) }
    val changed by rememberUpdatedState(onChanged)
    // Solo si algo cambió se vuelve a leer el entorno: el Wi-Fi y la señal BLE se reinician.
    val refresh = {
        val now = systemMissing(context)
        if (now != system) {
            system = now
            changed()
        }
    }
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { refresh() }
    // Al volver de Ajustes siempre se relee: encender algo no cambia ningún permiso.
    val settings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        system = systemMissing(context)
        changed()
    }

    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }

    // El Bluetooth apagado lo reporta la señal misma; no reinicia nada.
    val missing = if (beacon == BeaconState.BLUETOOTH_OFF) {
        system + Requirement.BLUETOOTH_OFF
    } else {
        system
    }
    val appInfo = {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))
        settings.launch(intent)
    }
    val fix = { requirement: Requirement ->
        when (requirement) {
            Requirement.LOCATION -> permissions.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
            // Android solo lo concede desde Ajustes: este permiso abre esa página.
            Requirement.BACKGROUND_LOCATION ->
                permissions.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
            Requirement.LOCATION_OFF ->
                settings.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            Requirement.NOTIFICATIONS -> requestNotifications(context, permissions::launch)
            Requirement.BLUETOOTH ->
                permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE))
            Requirement.BLUETOOTH_OFF ->
                settings.launch(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            // Directo al interruptor de Kinlo, sin buscarlo en la lista.
            Requirement.NOTIFICATION_ACCESS -> settings.launch(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, LISTENER).flattenToString(),
                ),
            )
            Requirement.CONTACTS ->
                permissions.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            Requirement.SMS -> permissions.launch(arrayOf(Manifest.permission.SEND_SMS))
        }
    }
    return RequirementsState(missing, fix) { appInfo() }
}

// El lector de notificaciones, por nombre: la UI no conoce la capa de datos.
private const val LISTENER = "com.mexadev.kinlo.data.hub.android.KinloNotificationListener"

private fun requestNotifications(context: Context, launch: (Array<String>) -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        return
    }
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .setData(Uri.fromParts("package", context.packageName, null))
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun systemMissing(context: Context): List<Requirement> {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
    val location = context.getSystemService(LocationManager::class.java)
    val notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        granted(Manifest.permission.POST_NOTIFICATIONS)
    return buildList {
        if (!fine) add(Requirement.LOCATION)
        if (fine && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
            add(Requirement.BACKGROUND_LOCATION)
        }
        if (location?.isLocationEnabled == false) add(Requirement.LOCATION_OFF)
        if (!notifications) add(Requirement.NOTIFICATIONS)
        if (!granted(Manifest.permission.BLUETOOTH_ADVERTISE)) add(Requirement.BLUETOOTH)
        val listeners = NotificationManagerCompat.getEnabledListenerPackages(context)
        if (context.packageName !in listeners) add(Requirement.NOTIFICATION_ACCESS)
        if (!granted(Manifest.permission.READ_CONTACTS)) add(Requirement.CONTACTS)
        val sms = context.packageManager
            .hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        if (sms && !granted(Manifest.permission.SEND_SMS)) add(Requirement.SMS)
    }
}
