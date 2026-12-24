// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo

import android.content.Context
import com.mexadev.kinlo.data.about.AndroidAboutRepository
import com.mexadev.kinlo.data.hub.MediaRelay
import com.mexadev.kinlo.data.hub.MessageRelay
import com.mexadev.kinlo.data.hub.NotificationRelay
import com.mexadev.kinlo.data.hub.android.AndroidAppCatalog
import com.mexadev.kinlo.data.hub.android.AndroidContactsSource
import com.mexadev.kinlo.data.hub.android.AndroidMediaSource
import com.mexadev.kinlo.data.hub.android.AndroidMessageSender
import com.mexadev.kinlo.data.hub.android.AndroidNotificationSource
import com.mexadev.kinlo.data.hub.android.ReplyHandle
import com.mexadev.kinlo.data.hub.lyrics.FileLyricsCache
import com.mexadev.kinlo.data.hub.lyrics.LrclibProvider
import com.mexadev.kinlo.data.link.LinkCoordinator
import com.mexadev.kinlo.data.link.PhoneProfile
import com.mexadev.kinlo.data.link.android.AndroidBatterySource
import com.mexadev.kinlo.data.link.android.AndroidKeystoreIdentity
import com.mexadev.kinlo.data.link.android.AndroidLinkLog
import com.mexadev.kinlo.data.link.android.AndroidMulticastGuard
import com.mexadev.kinlo.data.link.android.AndroidWifiSource
import com.mexadev.kinlo.data.link.android.BlePresenceBeacon
import com.mexadev.kinlo.data.link.store.LinkStore
import com.mexadev.kinlo.data.pairing.AndroidThisDeviceProvider
import com.mexadev.kinlo.domain.Clock
import com.mexadev.kinlo.domain.about.AboutRepository
import com.mexadev.kinlo.domain.link.LinkRepository
import com.mexadev.kinlo.domain.media.LyricsResolver
import com.mexadev.kinlo.domain.messages.ReplyBook
import com.mexadev.kinlo.domain.pairing.PairingRepository
import com.mexadev.kinlo.domain.pairing.ThisDeviceProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.security.SecureRandom

// Único lugar que conoce las implementaciones concretas.
class AppContainer(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clock = Clock { System.currentTimeMillis() }
    private val random = SecureRandom()

    val thisDevice: ThisDeviceProvider by lazy { AndroidThisDeviceProvider(context) }

    // Una sola identidad: la usa el enlace y la muestra «Acerca de».
    private val identity by lazy { AndroidKeystoreIdentity.loadOrCreate() }

    val linkCoordinator: LinkCoordinator by lazy {
        val wifi = AndroidWifiSource(context).also { it.start() }
        LinkCoordinator(
            identity = identity,
            store = LinkStore(context.noBackupFilesDir) { size ->
                ByteArray(size).also(random::nextBytes)
            },
            wifi = wifi,
            battery = AndroidBatterySource(context),
            beacon = BlePresenceBeacon(context, clock),
            multicast = AndroidMulticastGuard(context),
            clock = clock,
            scope = scope,
            profile = PhoneProfile(thisDevice.current().name, appVersion()),
            log = AndroidLinkLog,
            relays = listOf(
                NotificationRelay(notificationSource, apps, clock),
                MessageRelay(AndroidContactsSource(context), messageSender, apps),
                MediaRelay(
                    source = AndroidMediaSource(context, notificationSource.access, scope),
                    apps = apps,
                    lyrics = lyricsResolver,
                ),
            ),
        ).also { it.start() }
    }

    // Los chats que se pueden responder sin tocar el celular. Solo en memoria.
    private val replies = ReplyBook<ReplyHandle>()
    private val apps by lazy { AndroidAppCatalog(context) }
    private val messageSender by lazy { AndroidMessageSender(context, replies) }
    private val lyricsResolver by lazy {
        LyricsResolver(
            providers = listOf(LrclibProvider(appVersion())),
            cache = FileLyricsCache(File(context.cacheDir, "lyrics"), clock),
        )
    }

    // El lector de notificaciones de Android la busca aquí al conectarse.
    val notificationSource: AndroidNotificationSource by lazy {
        AndroidNotificationSource(context, replies, scope)
    }

    val pairingRepository: PairingRepository get() = linkCoordinator
    val linkRepository: LinkRepository get() = linkCoordinator

    val aboutRepository: AboutRepository by lazy {
        AndroidAboutRepository(context) { identity.fingerprint }
    }

    private fun appVersion(): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}
