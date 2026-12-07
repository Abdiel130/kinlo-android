// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.hub.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.RawContacts
import androidx.core.content.ContextCompat
import com.mexadev.kinlo.data.hub.ContactsSource
import com.mexadev.kinlo.domain.messages.Channel
import com.mexadev.kinlo.domain.messages.Contact
import com.mexadev.kinlo.domain.messages.ContactNumber
import com.mexadev.kinlo.domain.messages.NumberKind
import com.mexadev.kinlo.domain.messages.PhoneDigits

// La libreta del celular: cada contacto con sus números y las apps donde tiene cuenta. Se lee
// cuando una PC la pide (al abrir «Mensajes») y no se guarda nada.
class AndroidContactsSource(private val context: Context) : ContactsSource {

    override fun hasAccess(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CONTACTS,
    ) == PackageManager.PERMISSION_GRANTED

    override fun contacts(limit: Int): List<Contact> {
        if (!hasAccess()) return emptyList()
        val accounts = accounts()
        val builders = LinkedHashMap<Long, Builder>()
        context.contentResolver.query(
            Phone.CONTENT_URI,
            PHONE_COLUMNS,
            null,
            null,
            "${Phone.STARRED} DESC, ${Phone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC",
        )?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(Phone.CONTACT_ID)
            val name = cursor.getColumnIndexOrThrow(Phone.DISPLAY_NAME_PRIMARY)
            val starred = cursor.getColumnIndexOrThrow(Phone.STARRED)
            val number = cursor.getColumnIndexOrThrow(Phone.NUMBER)
            val normalized = cursor.getColumnIndexOrThrow(Phone.NORMALIZED_NUMBER)
            val type = cursor.getColumnIndexOrThrow(Phone.TYPE)
            val label = cursor.getColumnIndexOrThrow(Phone.LABEL)
            while (cursor.moveToNext()) {
                val contactId = cursor.getLong(id)
                if (contactId !in builders && builders.size >= limit) break
                val builder = builders.getOrPut(contactId) {
                    Builder(
                        contactId,
                        cursor.getString(name).orEmpty(),
                        cursor.getInt(starred) != 0,
                    )
                }
                // El número normalizado (+52…) sirve en cualquier app; si no hay, el escrito.
                val raw = cursor.getString(normalized) ?: cursor.getString(number) ?: continue
                val kind = kindOf(cursor.getInt(type))
                builder.add(ContactNumber(raw, kind, cursor.getString(label)))
            }
        }
        return builders.values
            .filter { it.name.isNotBlank() && it.numbers.isNotEmpty() }
            .map { it.build(accounts[it.id].orEmpty()) }
    }

    // Qué contactos tienen cuenta en cada app de mensajes: las apps crean su propio contacto.
    private fun accounts(): Map<Long, Set<Channel>> {
        val result = HashMap<Long, MutableSet<Channel>>()
        val types = ACCOUNT_TYPES.keys.toTypedArray()
        val selection = "${RawContacts.ACCOUNT_TYPE} IN (${types.joinToString { "?" }})"
        context.contentResolver.query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE),
            selection,
            types,
            null,
        )?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(RawContacts.CONTACT_ID)
            val type = cursor.getColumnIndexOrThrow(RawContacts.ACCOUNT_TYPE)
            while (cursor.moveToNext()) {
                val channel = ACCOUNT_TYPES[cursor.getString(type)] ?: continue
                result.getOrPut(cursor.getLong(id)) { mutableSetOf() } += channel
            }
        }
        return result
    }

    private fun kindOf(type: Int) = when (type) {
        Phone.TYPE_MOBILE, Phone.TYPE_WORK_MOBILE -> NumberKind.MOBILE
        Phone.TYPE_HOME -> NumberKind.HOME
        Phone.TYPE_WORK -> NumberKind.WORK
        else -> NumberKind.OTHER
    }

    private class Builder(val id: Long, val name: String, val starred: Boolean) {
        val numbers = mutableListOf<ContactNumber>()

        // El mismo número escrito de dos formas (o en dos cuentas) cuenta una sola vez.
        fun add(number: ContactNumber) {
            val tail = PhoneDigits.tail(number.number) ?: PhoneDigits.of(number.number)
            val repeated = numbers.any {
                (PhoneDigits.tail(it.number) ?: PhoneDigits.of(it.number)) == tail
            }
            if (!repeated) numbers += number
        }

        fun build(channels: Set<Channel>) = Contact(id.toString(), name, starred, numbers, channels)
    }

    private companion object {
        val PHONE_COLUMNS = arrayOf(
            Phone.CONTACT_ID,
            Phone.DISPLAY_NAME_PRIMARY,
            Phone.STARRED,
            Phone.NUMBER,
            Phone.NORMALIZED_NUMBER,
            Phone.TYPE,
            Phone.LABEL,
        )

        val ACCOUNT_TYPES = mapOf(
            "com.whatsapp" to Channel.WHATSAPP,
            "com.whatsapp.w4b" to Channel.WHATSAPP_BUSINESS,
            "org.telegram.messenger" to Channel.TELEGRAM,
            "org.thoughtcrime.securesms" to Channel.SIGNAL,
        )
    }
}
