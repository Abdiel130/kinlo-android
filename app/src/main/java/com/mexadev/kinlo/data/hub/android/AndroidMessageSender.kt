// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.mexadev.kinlo.R
import com.mexadev.kinlo.data.hub.ChannelInfo
import com.mexadev.kinlo.data.hub.MessageSender
import com.mexadev.kinlo.domain.messages.Channel
import com.mexadev.kinlo.domain.messages.PhoneDigits
import com.mexadev.kinlo.domain.messages.ReplyBook
import com.mexadev.kinlo.domain.messages.SendError
import com.mexadev.kinlo.domain.messages.SendOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.channels.Channel as Queue

private const val TAG = "Kinlo"

// Manda mensajes nuevos desde la PC.
//
// - SMS: sale directo con el permiso de enviar SMS.
// - Apps de mensajería: si hay un chat reciente con respuesta directa (de una notificación), sale
//   por ahí sin tocar el celular. Si no, el chat queda abierto en el celular con el texto listo
//   (WhatsApp lo escribe solo; en Telegram y Signal queda copiado para pegarlo).
class AndroidMessageSender(
    private val context: Context,
    private val replies: ReplyBook<ReplyHandle>,
) : MessageSender {
    private val requests = AtomicInteger()

    override fun channels(): List<ChannelInfo> = buildList {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            val app = Telephony.Sms.getDefaultSmsPackage(context) ?: DEFAULT_SMS_APP
            add(ChannelInfo(Channel.SMS, app, granted(Manifest.permission.SEND_SMS)))
        }
        APPS.filter { (_, app) -> installed(app) }
            .forEach { (channel, app) -> add(ChannelInfo(channel, app, ready = true)) }
    }

    override fun direct(numbers: List<String>, name: String?): Set<Channel> =
        APPS.filter { (_, app) ->
            numbers.any { replies.find(app, it, null) != null } ||
                replies.find(app, null, name) != null
        }.keys

    override suspend fun send(
        channel: Channel,
        to: String,
        text: String,
        name: String?,
    ): SendOutcome = withContext(Dispatchers.IO) {
        if (channel == Channel.SMS) return@withContext sms(to, text)
        val app = APPS[channel] ?: return@withContext SendOutcome.Failed(SendError.UNAVAILABLE)
        if (!installed(app)) return@withContext SendOutcome.Failed(SendError.UNAVAILABLE)
        val handle = replies.find(app, to, name)
        when {
            handle?.send(context, text) == true -> SendOutcome.Sent
            else -> open(channel, app, to, text, name)
        }
    }

    private suspend fun sms(to: String, text: String): SendOutcome {
        if (!granted(Manifest.permission.SEND_SMS)) return SendOutcome.Failed(SendError.NO_ACCESS)
        val manager = context.getSystemService(SmsManager::class.java)
            ?: return SendOutcome.Failed(SendError.UNAVAILABLE)
        val parts = manager.divideMessage(text)
        val action = "$SMS_SENT.${requests.incrementAndGet()}"
        val results = Queue<Int>(parts.size)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                results.trySend(resultCode)
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(action),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        try {
            val sent = ArrayList(
                parts.indices.map { part ->
                    PendingIntent.getBroadcast(
                        context,
                        part,
                        Intent(action).setPackage(context.packageName),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
                    )
                },
            )
            manager.sendMultipartTextMessage(to, null, parts, sent, null)
            // Sin respuesta del radio a tiempo, el mensaje sigue en cola: se cuenta como enviado.
            val delivered = withTimeoutOrNull(SMS_TIMEOUT_MILLIS) {
                (1..parts.size).all { results.receive() == Activity.RESULT_OK }
            }
            return if (delivered == false) {
                SendOutcome.Failed(SendError.FAILED)
            } else {
                SendOutcome.Sent
            }
        } catch (error: IllegalArgumentException) {
            Log.i(TAG, "SMS rechazado: ${error.message}")
            return SendOutcome.Failed(SendError.FAILED)
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    // Deja el chat abierto en el celular. Android no deja abrir pantallas desde segundo plano,
    // salvo con el permiso de mostrarse sobre otras apps: sin él, un aviso lo abre con un toque.
    private fun open(
        channel: Channel,
        app: String,
        to: String,
        text: String,
        name: String?,
    ): SendOutcome {
        val digits = PhoneDigits.of(to)
        val uri = when (channel) {
            Channel.WHATSAPP, Channel.WHATSAPP_BUSINESS ->
                "https://api.whatsapp.com/send?phone=$digits&text=${Uri.encode(text)}"
            Channel.TELEGRAM -> "tg://resolve?phone=$digits"
            Channel.SIGNAL -> "https://signal.me/#p/+$digits"
            Channel.SMS -> return SendOutcome.Failed(SendError.UNAVAILABLE)
        }
        if (channel == Channel.TELEGRAM || channel == Channel.SIGNAL) copy(text)
        val intent = Intent(Intent.ACTION_VIEW, uri.toUri())
            .setPackage(app)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Settings.canDrawOverlays(context)) {
            return try {
                context.startActivity(intent)
                SendOutcome.Opened
            } catch (error: ActivityNotFoundException) {
                Log.i(TAG, "no se pudo abrir el chat: ${error.message}")
                SendOutcome.Failed(SendError.UNAVAILABLE)
            }
        }
        return notifyReady(intent, name ?: to)
    }

    private fun notifyReady(intent: Intent, who: String): SendOutcome {
        val notifications = NotificationManagerCompat.from(context)
        val allowed = notifications.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                granted(Manifest.permission.POST_NOTIFICATIONS))
        if (!allowed) return SendOutcome.Failed(SendError.NO_ACCESS)
        notifications.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.compose_channel),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        val open = PendingIntent.getActivity(
            context,
            requests.incrementAndGet(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_message)
            .setContentTitle(context.getString(R.string.compose_ready_title, who))
            .setContentText(context.getString(R.string.compose_ready_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        return try {
            notifications.notify(NOTIFICATION_ID, notification)
            SendOutcome.Opened
        } catch (error: SecurityException) {
            Log.i(TAG, "sin permiso para avisar: ${error.message}")
            SendOutcome.Failed(SendError.NO_ACCESS)
        }
    }

    private fun copy(text: String) {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), text))
    }

    private fun installed(app: String) = try {
        context.packageManager.getApplicationInfo(app, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val SMS_SENT = "com.mexadev.kinlo.SMS_SENT"
        const val SMS_TIMEOUT_MILLIS = 6_000L
        const val DEFAULT_SMS_APP = "com.google.android.apps.messaging"
        const val CHANNEL_ID = "compose"
        const val NOTIFICATION_ID = 2

        val APPS = mapOf(
            Channel.WHATSAPP to "com.whatsapp",
            Channel.WHATSAPP_BUSINESS to "com.whatsapp.w4b",
            Channel.TELEGRAM to "org.telegram.messenger",
            Channel.SIGNAL to "org.thoughtcrime.securesms",
        )
    }
}
