package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.model.ChannelPlacement
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.sift.core.SiftCountries
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.livetv_guide_filter_all_countries
import nuvio.composeapp.generated.resources.livetv_guide_filter_country
import nuvio.composeapp.generated.resources.livetv_guide_filter_country_help
import nuvio.composeapp.generated.resources.livetv_guide_filter_loading_languages
import nuvio.composeapp.generated.resources.livetv_guide_filter_unknown_country
import org.jetbrains.compose.resources.stringResource

/**
 * The Country filter for Live TV's list and guide. Only what those two pages show is filtered:
 * Home rows, multiview and the player keep every channel.
 */
internal object LiveTvCountryFilter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class Known(val channels: List<LiveChannel>, val countries: Map<String, String>)

    @kotlin.concurrent.Volatile
    private var known: Known? = null

    /** Each channel's country, read from the playlist's own names (tidied names lose their label). */
    fun countriesOf(raw: List<LiveChannel>): Map<String, String> {
        known?.takeIf { it.channels === raw }?.let { return it.countries }
        return SiftCountries.detectAll(raw, { it.key }, { it.name }, { it.group }, { it.tvgId })
            .also { known = Known(raw, it) }
    }

    /** [LiveTvViewState.list] with the Country filter on top. */
    val list: StateFlow<LiveTvListState> by lazy {
        combine(
            LiveTvViewState.list, LiveTvRepository.channels,
            LiveTvPreferences.settings.map { it.guideFilterCountry to it.sequentialNumbers }.distinctUntilChanged(),
        ) { state, raw, (choice, renumber) ->
            if (choice.isEmpty()) state else state.onlyCountry(choice, countriesOf(raw), renumber)
        }.stateIn(scope, SharingStarted.Eagerly, LiveTvViewState.list.value)
    }

    fun select(choice: String) = LiveTvPreferences.updateSettings { it.copy(guideFilterCountry = choice) }
}

/** This list with only the channels from [choice]. A group left with nothing in it goes away. */
internal fun LiveTvListState.onlyCountry(choice: String, countries: Map<String, String>, renumber: Boolean = false): LiveTvListState {
    fun keeps(channel: LiveChannel) = SiftCountries.matches(choice, countries[ChannelPlacement.baseKeyOf(channel.key)])
    return copy(
        sections = sections.mapNotNull { section ->
            if (section.channels.isEmpty()) return@mapNotNull section
            val left = section.channels.filter(::keeps)
            when (left.size) {
                0 -> null
                section.channels.size -> section
                else -> LiveGroupSection(
                    section.group.copy(count = left.size),
                    if (renumber) left.mapIndexed { i, c -> c.copy(number = i + 1) } else left,
                )
            }
        },
        visible = visible.filter(::keeps),
    )
}

@Composable
internal fun countryLabel(choice: String): String = when (choice) {
    "" -> stringResource(Res.string.livetv_guide_filter_all_countries)
    SiftCountries.UNKNOWN -> stringResource(Res.string.livetv_guide_filter_unknown_country)
    else -> SiftCountries.name(choice)
}

/** Picks the country Live TV shows, with how many channels each one has. */
@Composable
internal fun LiveTvCountryDialog(onDismiss: () -> Unit) {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val raw by LiveTvRepository.channels.collectAsStateWithLifecycle()
    val choice = settings.guideFilterCountry
    val choices by produceState<List<Pair<String, Int>>?>(null, raw) {
        value = withContext(Dispatchers.Default) { SiftCountries.choices(LiveTvCountryFilter.countriesOf(raw), raw.size) }
    }
    fun pick(code: String) {
        LiveTvCountryFilter.select(code)
        onDismiss()
    }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.livetv_guide_filter_country)) {
        Text(stringResource(Res.string.livetv_guide_filter_country_help), style = MaterialTheme.typography.bodySmall)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
        ) {
            item { DialogOption(text = countryLabel(""), selected = choice.isEmpty(), onClick = { pick("") }) }
            val found = choices
            if (found == null) item {
                Text(stringResource(Res.string.livetv_guide_filter_loading_languages), style = MaterialTheme.typography.bodySmall)
            } else {
                // A saved country the playlist no longer has stays in the list, so it's clear why it's empty.
                val shown = if (choice.isEmpty() || found.any { it.first == choice }) found else listOf(choice to 0) + found
                items(shown, key = { it.first }) { (code, count) ->
                    DialogOption(text = countryLabel(code) + " · " + count, selected = code == choice, onClick = { pick(code) })
                }
            }
        }
        DialogButtons { DialogButton(text = stringResource(Res.string.action_close), onClick = onDismiss) }
    }
}
