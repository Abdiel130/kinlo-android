// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.ui.about

import android.content.ClipData
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.mexadev.kinlo.R
import com.mexadev.kinlo.domain.about.ComponentKind
import com.mexadev.kinlo.domain.about.PhoneFacts
import com.mexadev.kinlo.domain.about.ThirdPartyComponent
import com.mexadev.kinlo.domain.about.groupedFingerprint
import com.mexadev.kinlo.ui.components.Label
import com.mexadev.kinlo.ui.components.LinkRings
import com.mexadev.kinlo.ui.components.Pill
import com.mexadev.kinlo.ui.components.Rise
import com.mexadev.kinlo.ui.theme.Kinlo
import com.mexadev.kinlo.ui.theme.KinloMotion
import com.mexadev.kinlo.ui.theme.KinloRadius
import com.mexadev.kinlo.ui.theme.KinloSize
import com.mexadev.kinlo.ui.theme.KinloSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val COPIED_MILLIS = 1_600L
private const val TRACK_ALPHA = 0.6f
private const val CHIP_ALPHA = 0.1f
private const val CHIP_EDGE_ALPHA = 0.3f
private const val NAME_SHARE = 2f
private const val CLIP_LABEL = "Kinlo"

// Lo que «Acerca de» le pide a quien la muestra.
data class AboutActions(
    val onTab: (AboutTab) -> Unit,
    val onQuery: (String) -> Unit,
    val onRead: (ThirdPartyComponent) -> Unit,
    val onReadOwn: () -> Unit,
    val onBackFromReading: () -> Unit,
)

// Acerca de Kinlo. Arriba, qué es Kinlo y sus avisos legales (GPL-3.0, sección 5 d): el
// copyright, que se ofrece sin garantía y cómo leer la licencia. Abajo, tres pestañas: cómo es
// este celular para Kinlo, los créditos y las licencias de todo lo que viaja dentro del APK.
@Composable
fun AboutScreen(
    state: AboutUiState,
    visible: Boolean,
    actions: AboutActions,
    modifier: Modifier = Modifier,
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KinloSpacing.s6,
            end = KinloSpacing.s6,
            top = top + KinloSize.islandGap + KinloSize.islandCompact + KinloSpacing.s7,
            bottom = bottom + KinloSpacing.s8,
        ),
        verticalArrangement = Arrangement.spacedBy(KinloSpacing.s4),
    ) {
        item(key = "brand") { Rise(0, visible) { Brand(state.facts) } }
        item(key = "title") { Rise(1, visible) { Title() } }
        item(key = "intro") { Rise(2, visible) { Intro() } }
        item(key = "legal") { Rise(3, visible) { Legal(actions.onReadOwn) } }
        item(key = "tabs") { Rise(4, visible) { Tabs(state.tab, actions.onTab) } }
        when (state.tab) {
            AboutTab.PHONE -> item(key = "phone") {
                Rise(5, visible) { PhoneCard(state) }
            }
            AboutTab.CREDITS -> item(key = "credits") {
                Rise(5, visible) { Credits(state.total) { actions.onTab(AboutTab.LICENSES) } }
            }
            AboutTab.LICENSES -> licenses(state, actions)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.licenses(
    state: AboutUiState,
    actions: AboutActions,
) {
    val reading = state.reading
    if (reading != null) {
        item(key = "reading") { ReadingHeader(reading, actions.onBackFromReading) }
        item(key = "reading-text") { LicenseText(reading.text) }
        return
    }
    item(key = "search") {
        SearchField(state.query, state.components.size, state.total, actions.onQuery)
    }
    if (state.query.isBlank()) {
        item(key = "own") { OwnRow(actions.onReadOwn) }
    }
    if (state.components.isEmpty()) {
        item(key = "empty") {
            Text(
                text = stringResource(R.string.about_no_match),
                style = Kinlo.type.small,
                color = Kinlo.colors.textMid,
                modifier = Modifier.padding(vertical = KinloSpacing.s5),
            )
        }
    }
    items(state.components, key = { "c${it.id}" }) { component ->
        ComponentRow(component) { actions.onRead(component) }
    }
}

// ── Arriba: la marca, la promesa y lo legal ──────────────────────────────────────────────────

@Composable
private fun Brand(facts: PhoneFacts?) {
    val colors = Kinlo.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LinkRings(
            modifier = Modifier.size(KinloSize.islandRingsWidth, KinloSize.islandRingsHeight),
            phoneColor = colors.mint,
            pcColor = colors.textHi,
            gapColor = colors.bg,
        )
        Column {
            Text(stringResource(R.string.app_name), style = Kinlo.type.title, color = colors.textHi)
            if (facts != null) {
                Label(stringResource(R.string.about_version, facts.appVersion, facts.protocol))
            }
        }
    }
}

@Composable
private fun Title() {
    Column {
        Text(
            text = stringResource(R.string.about_title),
            style = Kinlo.type.display,
            color = Kinlo.colors.textHi,
        )
        // La palabra emotiva de la pantalla: la promesa de Kinlo.
        Text(
            text = stringResource(R.string.about_accent),
            style = Kinlo.type.accent,
            color = Kinlo.colors.mint,
        )
    }
}

@Composable
private fun Intro() {
    Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s5)) {
        Text(
            text = stringResource(R.string.about_body),
            style = Kinlo.type.body,
            color = Kinlo.colors.textMid,
        )
        Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s3)) {
            Principle(R.drawable.ic_lock, R.string.about_principle_local)
            Principle(R.drawable.ic_monitor, R.string.about_principle_near)
            Principle(R.drawable.ic_phone, R.string.about_principle_keys)
        }
    }
}

@Composable
private fun Principle(@DrawableRes icon: Int, @StringRes text: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s3)) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = Kinlo.colors.textLo,
            modifier = Modifier.padding(top = KinloSize.hairline).size(KinloSize.icon),
        )
        Text(stringResource(text), style = Kinlo.type.small, color = Kinlo.colors.textMid)
    }
}

// Avisos legales de la GPL-3.0: copyright, sin garantía y cómo leer la licencia.
@Composable
private fun Legal(onLicense: () -> Unit) {
    val uri = LocalUriHandler.current
    val repository = stringResource(R.string.about_repository_url)
    Column(
        modifier = Modifier.padding(top = KinloSpacing.s2),
        verticalArrangement = Arrangement.spacedBy(KinloSpacing.s3),
    ) {
        Text(
            text = stringResource(R.string.about_legal),
            style = Kinlo.type.small,
            color = Kinlo.colors.textLo,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s2)) {
            Pill(stringResource(R.string.about_license), onClick = onLicense)
            Pill(
                text = stringResource(R.string.about_source),
                onClick = { uri.openUri(repository) },
                icon = R.drawable.ic_external,
            )
        }
    }
}

// ── Pestañas ─────────────────────────────────────────────────────────────────────────────────

@Composable
private fun Tabs(selected: AboutTab, onTab: (AboutTab) -> Unit) {
    val colors = Kinlo.colors
    Row(
        modifier = Modifier
            .padding(top = KinloSpacing.s4)
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.surface.copy(alpha = TRACK_ALPHA))
            .border(KinloSize.hairline, colors.hairline, CircleShape)
            .padding(KinloSize.hairline * 2),
    ) {
        Tab(R.string.about_tab_phone, selected == AboutTab.PHONE) { onTab(AboutTab.PHONE) }
        Tab(R.string.about_tab_credits, selected == AboutTab.CREDITS) { onTab(AboutTab.CREDITS) }
        Tab(R.string.about_tab_licenses, selected == AboutTab.LICENSES) {
            onTab(AboutTab.LICENSES)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tab(
    @StringRes text: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = Kinlo.colors
    val fill by animateColorAsState(
        targetValue = if (selected) colors.surfaceRaised else colors.surfaceRaised.copy(alpha = 0f),
        animationSpec = tween(KinloMotion.MICRO),
        label = "tab-fill",
    )
    val ink by animateColorAsState(
        targetValue = if (selected) colors.textHi else colors.textLo,
        animationSpec = tween(KinloMotion.MICRO),
        label = "tab-ink",
    )
    Box(
        modifier = Modifier
            .weight(1f)
            .height(KinloSize.pill - KinloSpacing.s1)
            .clip(CircleShape)
            .background(fill)
            .border(
                KinloSize.hairline,
                if (selected) colors.hairline else colors.hairline.copy(alpha = 0f),
                CircleShape,
            )
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Label(stringResource(text), color = ink, singleLine = true)
    }
}

// ── Este celular ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun PhoneCard(state: AboutUiState) {
    val facts = state.facts ?: return
    val colors = Kinlo.colors
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MILLIS)
            copied = false
        }
    }
    val diagnostics = stringResource(
        R.string.about_diagnostics,
        facts.appVersion,
        facts.protocol,
        facts.androidVersion,
        facts.sdk,
        facts.model,
        state.pcCount,
    )
    Card {
        FactRow(
            R.string.about_fact_device to facts.model,
            R.string.about_fact_android to stringResource(
                R.string.about_fact_android_value,
                facts.androidVersion,
                facts.sdk,
            ),
        )
        FactRow(
            R.string.about_fact_version to stringResource(
                R.string.about_fact_version_value,
                facts.appVersion,
            ),
            R.string.about_fact_protocol to stringResource(
                R.string.about_fact_protocol_value,
                facts.protocol,
            ),
        )
        FactRow(
            R.string.about_fact_pcs to state.pcCount.toString(),
            R.string.about_fact_network to (
                state.networkName ?: stringResource(R.string.about_fact_network_unknown)
                ),
        )
        Spacer(
            Modifier.fillMaxWidth().height(KinloSize.hairline).background(colors.hairline),
        )
        Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s1)) {
            Label(stringResource(R.string.about_fact_fingerprint))
            Text(
                text = groupedFingerprint(facts.fingerprint),
                style = Kinlo.type.label,
                color = colors.textHi,
            )
        }
        Text(
            text = stringResource(R.string.about_fingerprint_hint),
            style = Kinlo.type.small,
            color = colors.textMid,
        )
        Pill(
            text = stringResource(if (copied) R.string.about_copied else R.string.about_copy),
            onClick = {
                scope.launch {
                    clipboard.setClipEntry(
                        ClipEntry(ClipData.newPlainText(CLIP_LABEL, diagnostics)),
                    )
                    copied = true
                }
            },
            icon = R.drawable.ic_copy,
            color = if (copied) colors.mint else colors.textMid,
        )
    }
}

@Composable
private fun FactRow(first: Pair<Int, String>, second: Pair<Int, String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s5)) {
        Fact(first.first, first.second, Modifier.weight(1f))
        Fact(second.first, second.second, Modifier.weight(1f))
    }
}

@Composable
private fun Fact(@StringRes title: Int, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(KinloSpacing.s1)) {
        Label(stringResource(title), singleLine = true)
        Text(value, style = Kinlo.type.small, color = Kinlo.colors.textHi)
    }
}

// Tarjeta de la identidad: superficie, hairline y radio de tarjeta.
@Composable
private fun Card(content: @Composable () -> Unit) {
    val colors = Kinlo.colors
    val shape = RoundedCornerShape(KinloRadius.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(KinloSize.hairline, colors.hairline, shape)
            .padding(KinloSpacing.s5),
        verticalArrangement = Arrangement.spacedBy(KinloSpacing.s5),
    ) { content() }
}

// ── Créditos ─────────────────────────────────────────────────────────────────────────────────

private data class Credit(val name: String, @StringRes val role: Int, val license: String)

private val CREDITS = listOf(
    Credit("Kotlin", R.string.about_credit_kotlin, "APACHE-2.0"),
    Credit("Jetpack Compose", R.string.about_credit_compose, "APACHE-2.0"),
    Credit("CameraX", R.string.about_credit_camerax, "APACHE-2.0"),
    Credit("ZXing", R.string.about_credit_zxing, "APACHE-2.0"),
    Credit("kotlinx", R.string.about_credit_kotlinx, "APACHE-2.0"),
    Credit("Geist · Geist Mono", R.string.about_credit_geist, "OFL-1.1"),
    Credit("Instrument Serif", R.string.about_credit_instrument, "OFL-1.1"),
)

@Composable
private fun Credits(total: Int, onSeeAll: () -> Unit) {
    val colors = Kinlo.colors
    Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s3)) {
        Text(
            text = stringResource(R.string.about_credits_intro),
            style = Kinlo.type.small,
            color = colors.textMid,
        )
        CREDITS.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s2)) {
                pair.forEach { CreditTile(it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text(
            text = stringResource(R.string.about_credits_more, total),
            style = Kinlo.type.small,
            color = colors.textMid,
            modifier = Modifier.padding(top = KinloSpacing.s2),
        )
        Pill(stringResource(R.string.about_see_all), onSeeAll, icon = R.drawable.ic_search)
    }
}

@Composable
private fun CreditTile(credit: Credit, modifier: Modifier = Modifier) {
    val colors = Kinlo.colors
    val shape = RoundedCornerShape(KinloRadius.tile)
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.surface)
            .border(KinloSize.hairline, colors.hairline, shape)
            .padding(KinloSpacing.s4),
        verticalArrangement = Arrangement.spacedBy(KinloSpacing.s1),
    ) {
        Text(
            text = credit.name,
            style = Kinlo.type.small,
            color = colors.textHi,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(credit.role),
            style = Kinlo.type.small,
            color = colors.textMid,
            minLines = 2,
        )
        Label(credit.license, singleLine = true)
    }
}

// ── Licencias ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun SearchField(query: String, shown: Int, total: Int, onQuery: (String) -> Unit) {
    val colors = Kinlo.colors
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = Kinlo.type.body.copy(color = colors.textHi),
        cursorBrush = SolidColor(colors.mint),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(KinloSize.pill + KinloSpacing.s1)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(KinloSize.hairline, colors.hairline, CircleShape)
                    .padding(horizontal = KinloSpacing.s4),
                horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = null,
                    tint = colors.textLo,
                    modifier = Modifier.size(KinloSize.icon),
                )
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.about_search_hint),
                            style = Kinlo.type.body,
                            color = colors.textLo,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
                Label(stringResource(R.string.about_count, shown, total), singleLine = true)
            }
        },
    )
}

@Composable
private fun OwnRow(onClick: () -> Unit) {
    ListRow(
        title = stringResource(R.string.app_name),
        subtitle = stringResource(R.string.about_own_row),
        license = OWN_SPDX,
        lit = true,
        onClick = onClick,
    )
}

@Composable
private fun ComponentRow(component: ThirdPartyComponent, onClick: () -> Unit) {
    ListRow(
        title = component.name,
        subtitle = when {
            component.version.isNotEmpty() ->
                stringResource(R.string.about_version_short, component.version)
            else -> component.authors
        },
        license = component.license,
        lit = false,
        onClick = onClick,
    )
}

@Composable
private fun ListRow(
    title: String,
    subtitle: String,
    license: String,
    lit: Boolean,
    onClick: () -> Unit,
) {
    val colors = Kinlo.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(KinloRadius.chip))
            .clickable(onClick = onClick)
            .padding(vertical = KinloSpacing.s2),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(KinloSpacing.s3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Dos tercios para el nombre y uno para la licencia, alineada a la derecha.
            Column(
                modifier = Modifier.weight(NAME_SHARE),
                verticalArrangement = Arrangement.spacedBy(KinloSize.hairline),
            ) {
                Text(
                    text = title,
                    style = Kinlo.type.small,
                    color = if (lit) colors.mint else colors.textHi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Label(subtitle, singleLine = true)
            }
            // Una licencia doble («Apache-2.0 AND BSD-3-Clause») baja de renglón, no se corta.
            Text(
                text = license.uppercase(),
                modifier = Modifier.weight(1f),
                style = Kinlo.type.label,
                color = colors.textLo,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun ReadingHeader(reading: Reading, onBack: () -> Unit) {
    val colors = Kinlo.colors
    val uri = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(KinloSpacing.s3)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Pill(stringResource(R.string.about_back_all), onBack, icon = R.drawable.ic_back)
            Spacer(Modifier.weight(1f))
            if (reading.url.startsWith(HTTPS)) {
                Pill(
                    text = stringResource(R.string.about_project),
                    onClick = { uri.openUri(reading.url) },
                    icon = R.drawable.ic_external,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(KinloSize.hairline * 2)) {
            Text(reading.name, style = Kinlo.type.title, color = colors.textHi)
            Label(kindLine(reading))
        }
        LicenseChip(reading.license)
        if (reading.authors.isNotEmpty()) {
            Text(
                text = stringResource(R.string.about_by, reading.authors),
                style = Kinlo.type.small,
                color = colors.textMid,
            )
        }
        Spacer(Modifier.fillMaxWidth().height(KinloSize.hairline).background(colors.hairline))
    }
}

@Composable
private fun kindLine(reading: Reading): String {
    val kind = stringResource(
        when (reading.kind) {
            ComponentKind.LIBRARY -> R.string.about_kind_library
            ComponentKind.FONT -> R.string.about_kind_font
            null -> R.string.about_kind_app
        },
    )
    if (reading.version.isEmpty()) return kind
    return "$kind · ${stringResource(R.string.about_version_short, reading.version)}"
}

@Composable
private fun LicenseChip(license: String) {
    val mint = Kinlo.colors.mint
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(mint.copy(alpha = CHIP_ALPHA))
            .border(KinloSize.hairline, mint.copy(alpha = CHIP_EDGE_ALPHA), CircleShape)
            .padding(horizontal = KinloSpacing.s3, vertical = KinloSpacing.s1),
    ) {
        Label(license, color = mint)
    }
}

@Composable
private fun LicenseText(text: String) {
    Text(
        text = text,
        style = Kinlo.type.label.copy(letterSpacing = Kinlo.type.small.letterSpacing),
        color = Kinlo.colors.textMid,
    )
}

private const val OWN_SPDX = "GPL-3.0-only"
private const val HTTPS = "https://"
