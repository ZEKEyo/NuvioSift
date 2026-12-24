package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.Menu
import com.nuvio.app.core.ui.MenuItem
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.livetv.sports.League
import com.nuvio.app.features.livetv.sports.Sport
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_done
import nuvio.composeapp.generated.resources.livetv_sports_edit_league_list
import nuvio.composeapp.generated.resources.livetv_sports_following
import nuvio.composeapp.generated.resources.livetv_sports_hidden_count
import nuvio.composeapp.generated.resources.livetv_sports_leagues_remove_desc
import nuvio.composeapp.generated.resources.livetv_sports_more_leagues
import nuvio.composeapp.generated.resources.livetv_sports_no_leagues_match
import nuvio.composeapp.generated.resources.livetv_sports_on_all_events
import nuvio.composeapp.generated.resources.livetv_sports_search_leagues
import nuvio.composeapp.generated.resources.livetv_sports_showing_leagues
import org.jetbrains.compose.resources.pluralStringResource
import com.nuvio.app.features.livetv.sports.SportsCatalog
import com.nuvio.app.features.livetv.sports.SportsFollows
import com.nuvio.app.features.livetv.sports.SportsRepository
import com.nuvio.app.features.livetv.sports.SportsSettings
import nuvio.composeapp.generated.resources.livetv_sports_leagues_all_off
import nuvio.composeapp.generated.resources.livetv_sports_leagues_all_on
import nuvio.composeapp.generated.resources.livetv_source_move_down
import nuvio.composeapp.generated.resources.livetv_source_move_up
import nuvio.composeapp.generated.resources.mgp_leagues_hold_to_move
import org.jetbrains.compose.resources.stringResource

/** The row at the top of All Events: how many leagues are showing, and the way into Edit League List. */
@Composable
internal fun LeaguesBar(settings: SportsSettings, follows: SportsFollows, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val repo = SportsRepository
    val count = remember(settings, follows) { repo.activeLeagues(settings, follows).size }
    val hidden = remember(settings, follows) { repo.hiddenLeagueCount(settings, follows) }
    val summary = pluralStringResource(Res.plurals.livetv_sports_showing_leagues, count, count) +
        if (hidden > 0) " · " + stringResource(Res.string.livetv_sports_hidden_count, hidden) else ""
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.card)
            .background(tokens.colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = NuvioTokens.Space.s12, vertical = NuvioTokens.Space.s12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        Text(summary, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textSecondary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(stringResource(Res.string.livetv_sports_edit_league_list) + " ›", style = MaterialTheme.typography.bodyMedium, color = tokens.colors.accent, fontWeight = FontWeight.Medium)
    }
}

/**
 * Every league the app knows, to turn on or off for All Events: the ones showing now first, then
 * the rest (other regions too). Leagues you follow show "Following" and stay on. The order stays
 * fixed while the sheet is open, so a row doesn't jump when you tick it. Typing narrows the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LeaguesSheet(onDismiss: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val repo = SportsRepository
    val settings by repo.settings.collectAsStateWithLifecycle()
    val follows by repo.follows.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filter by remember { mutableStateOf("") }
    val mine = remember(follows) { repo.followedLeagueIds(follows) }
    // Follows your own order too (press and hold a league to move it), so a moved league is seen in its new place.
    val ordered = remember(settings.region, settings.leagueOrder) { SportsCatalog.ordered(settings) }
    val onWhenOpened = remember { repo.activeLeagues(settings, follows).mapTo(HashSet()) { it.id } }
    val query = filter.trim()
    // Resolved in the composable body: the search runs inside remember, where stringResource can't be called.
    val sportLabels = mutableMapOf<Sport, String>()
    for (sport in Sport.entries) sportLabels[sport] = stringResource(sport.labelRes)
    val found = remember(query, ordered, sportLabels) {
        if (query.isEmpty()) emptyList()
        else ordered.filter { it.name.contains(query, true) || it.short.contains(query, true) || sportLabels[it.sport]?.contains(query, true) == true }
    }
    val top = remember(ordered) { ordered.filter { it.id in onWhenOpened } }
    val more = remember(ordered) { ordered.filter { it.id !in onWhenOpened } }

    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, fullHeight = true) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        ) {
            Text(stringResource(Res.string.livetv_sports_edit_league_list), style = MaterialTheme.typography.titleMedium, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            DialogButton(text = stringResource(Res.string.action_done), style = DialogButtonStyle.Primary, onClick = onDismiss)
        }
        Text(
            stringResource(Res.string.livetv_sports_leagues_remove_desc) + " " + stringResource(Res.string.mgp_leagues_hold_to_move),
            style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted,
            modifier = Modifier.padding(horizontal = NuvioTokens.Space.s16),
        )
        NuvioInputField(value = filter, onValueChange = { filter = it }, placeholder = stringResource(Res.string.livetv_sports_search_leagues), modifier = Modifier.padding(horizontal = NuvioTokens.Space.s16))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
            contentPadding = PaddingValues(start = NuvioTokens.Space.s16, end = NuvioTokens.Space.s16, top = NuvioTokens.Space.s8, bottom = nuvioSafeBottomPadding(NuvioTokens.Space.s16)),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
        ) {
            if (query.isNotEmpty()) {
                if (found.isEmpty()) item(key = "none") { Text(stringResource(Res.string.livetv_sports_no_leagues_match), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted) }
                // Everything it found at once (type a sport, say "hockey", for the whole sport): turns
                // them all on when any can be, otherwise all off. Leagues you follow stay on.
                val switchable = found.filter { it.id !in mine }
                if (switchable.size > 1) item(key = "bulk") {
                    val turnOn = switchable.any { !SportsCatalog.shown(it, settings) }
                    LeaguesBulkRow(
                        stringResource(if (turnOn) Res.string.livetv_sports_leagues_all_on else Res.string.livetv_sports_leagues_all_off, switchable.size),
                    ) { SportsRepository.setLeaguesShown(switchable, turnOn) }
                }
                items(found, key = { "f/" + it.id }) { l -> LeagueChoiceRow(l, settings, mine) }
            } else {
                item(key = "h-on") { LeaguesHeading(stringResource(Res.string.livetv_sports_on_all_events)) }
                items(top, key = { "on/" + it.id }) { l -> LeagueChoiceRow(l, settings, mine) }
                if (more.isNotEmpty()) {
                    item(key = "h-more") { LeaguesHeading(stringResource(Res.string.livetv_sports_more_leagues)) }
                    items(more, key = { "more/" + it.id }) { l -> LeagueChoiceRow(l, settings, mine) }
                }
            }
        }
    }
}

@Composable
private fun LeaguesBulkRow(label: String, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.card)
            .background(tokens.colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = NuvioTokens.Space.s12, vertical = NuvioTokens.Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.accent, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LeaguesHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.nuvio.colors.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = NuvioTokens.Space.s8))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LeagueChoiceRow(league: League, settings: SportsSettings, followed: Set<String>) {
    val tokens = MaterialTheme.nuvio
    val following = league.id in followed
    val on = following || SportsCatalog.shown(league, settings)
    // Press and hold: move the league up or down among its sport's leagues (its place in Sports).
    var moveMenu by remember { mutableStateOf(false) }
    Box {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.card)
            .background(tokens.colors.surface)
            .combinedClickable(onLongClick = { moveMenu = true }) { if (!following) SportsRepository.toggleLeagueShown(league) }
            .padding(horizontal = NuvioTokens.Space.s12, vertical = NuvioTokens.Space.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
    ) {
        LeagueMark(league, 28.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(league.name, style = MaterialTheme.typography.bodyLarge, color = tokens.colors.textPrimary, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(league.sport.labelRes), style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (following) {
            Text(stringResource(Res.string.livetv_sports_following), style = MaterialTheme.typography.labelMedium, color = tokens.colors.textMuted)
        } else {
            Checkbox(checked = on, onCheckedChange = null)
        }
    }
    if (moveMenu) {
        val sportLeagues = remember(settings) { SportsCatalog.ordered(settings).filter { it.sport == league.sport } }
        val i = sportLeagues.indexOfFirst { it.id == league.id }
        Menu(expanded = true, onDismissRequest = { moveMenu = false }) {
            MenuItem(stringResource(Res.string.livetv_source_move_up, league.name), enabled = i > 0, onClick = {
                SportsRepository.updateSettings { SportsCatalog.moveLeague(league, -1, it) }; moveMenu = false
            })
            MenuItem(stringResource(Res.string.livetv_source_move_down, league.name), enabled = i in 0 until sportLeagues.lastIndex, onClick = {
                SportsRepository.updateSettings { SportsCatalog.moveLeague(league, 1, it) }; moveMenu = false
            })
        }
    }
    }
}
