// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.mexadev.kinlo.domain.messages.Conversation
import com.mexadev.kinlo.domain.notify.ChatMessage
import com.mexadev.kinlo.domain.notify.PhoneNotification

private const val TAG = "Kinlo"

// Cómo responder a un chat desde su notificación: la intención de la app y sus campos.
class ReplyHandle(private val intent: PendingIntent, private val inputs: List<RemoteInput>) {
    // Llena los campos de texto libre y le entrega la respuesta a la app, como si se hubiera
    // escrito en la notificación.
    fun send(context: Context, text: String): Boolean {
        val results = Bundle()
        inputs.forEach { results.putCharSequence(it.resultKey, text) }
        val fill = Intent()
        RemoteInput.addResultsToIntent(inputs.toTypedArray(), fill, results)
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return try {
            intent.send(context, 0, fill)
            true
        } catch (error: PendingIntent.CanceledException) {
            Log.i(TAG, "la app ya no acepta respuestas en ese chat: ${error.message}")
            false
        }
    }
}

// Una notificación leída: lo que se comparte y, si es un chat, cómo responderle.
class ReadNotification(
    val item: PhoneNotification,
    val reply: ReplyHandle?,
    val conversation: Conversation?,
)

// Traduce las notificaciones de Android a lo que Kinlo comparte.
class NotificationReader(
    private val context: Context,
    private val media: NotificationMediaStore,
) {

    fun read(
        sbn: StatusBarNotification,
        ranking: NotificationListenerService.Ranking?,
    ): ReadNotification {
        val notification = sbn.notification
        val extras = notification.extras
        val style = NotificationCompat.MessagingStyle
            .extractMessagingStyleFromNotification(notification)
        val messages = style?.let(::messagesOf).orEmpty()
        val bigPicture = if (style == null) media.fromBigPicture(extras) else null
        val title = style?.conversationTitle?.toString()
            ?: extras.text(Notification.EXTRA_TITLE_BIG)
            ?: extras.text(Notification.EXTRA_TITLE)
            ?: ""
        val text = messages.lastOrNull()?.text ?: bodyOf(extras)
        val reply = replyOf(notification)
        val flags = notification.flags
        val item = PhoneNotification(
            key = sbn.key,
            app = sbn.packageName,
            title = title.trim(),
            text = text.trim(),
            postedAt = notification.`when`.takeIf { it > 0 } ?: sbn.postTime,
            conversation = style != null,
            canReply = reply != null,
            group = sbn.groupKey,
            summary = flags and Notification.FLAG_GROUP_SUMMARY != 0,
            clearable = sbn.isClearable && !sbn.isOngoing,
            alerting = alerting(ranking),
            onlyAlertOnce = flags and Notification.FLAG_ONLY_ALERT_ONCE != 0,
            messages = messages,
            avatar = avatarOf(notification),
            media = bigPicture,
        )
        val conversation = reply?.let {
            Conversation(sbn.packageName, title, notification.shortcutId)
        }
        return ReadNotification(item, reply, conversation)
    }

    // La acción de responder con texto libre, si la notificación la tiene.
    fun replyOf(notification: Notification): ReplyHandle? {
        val actions = notification.actions ?: return null
        val action = actions.firstOrNull {
            it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY && it.hasFreeForm()
        } ?: actions.firstOrNull { it.hasFreeForm() } ?: return null
        val inputs = action.remoteInputs.filter { it.allowFreeFormInput }
        val intent = action.actionIntent ?: return null
        return ReplyHandle(intent, inputs)
    }

    private fun Notification.Action.hasFreeForm() =
        remoteInputs?.any { it.allowFreeFormInput } == true

    private fun messagesOf(style: NotificationCompat.MessagingStyle): List<ChatMessage> {
        val user = style.user
        return style.messages.mapNotNull { message ->
            val text = message.text?.toString()?.trim().orEmpty()
            val attachment = message.dataUri?.let { uri -> media.fromUri(uri, message.dataMimeType) }
            if (text.isBlank() && attachment == null) return@mapNotNull null
            val person = message.person
            val me = person == null || (user.key != null && person.key == user.key)
            val sender = person?.name?.toString() ?: user.name?.toString().orEmpty()
            ChatMessage(sender, text, message.timestamp, me, attachment)
        }
    }

    private fun bodyOf(extras: Bundle): String {
        extras.text(Notification.EXTRA_BIG_TEXT)?.let { return it }
        extras.text(Notification.EXTRA_TEXT)?.let { return it }
        // Estilo de bandeja (correos agrupados): una línea por elemento.
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        return lines?.joinToString("\n").orEmpty()
    }

    private fun Bundle.text(key: String): String? =
        getCharSequence(key)?.toString()?.takeIf { it.isNotBlank() }

    // Android la avisaría: tiene importancia para sonar y No molestar la deja pasar.
    private fun alerting(ranking: NotificationListenerService.Ranking?): Boolean {
        ranking ?: return true
        return ranking.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            ranking.matchesInterruptionFilter() &&
            !ranking.isSuspended
    }

    private fun avatarOf(notification: Notification): ByteArray? {
        val icon = notification.getLargeIcon() ?: return null
        return try {
            icon.loadDrawable(context)?.toPng()
        } catch (error: SecurityException) {
            // Una foto en un archivo de la app que no se deja leer: va sin foto.
            Log.i(TAG, "no se pudo leer la foto de una notificación: ${error.message}")
            null
        }
    }
}
