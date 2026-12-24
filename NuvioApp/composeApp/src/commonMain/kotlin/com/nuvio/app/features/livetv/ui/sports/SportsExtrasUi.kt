package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.sports.GameExtras
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.Side
import com.nuvio.app.features.livetv.sports.SportsDates
import com.nuvio.app.features.livetv.sports.SportsEvent
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_network_location_away
import nuvio.composeapp.generated.resources.livetv_network_location_home
import nuvio.composeapp.generated.resources.livetv_sports_match_attendance
import nuvio.composeapp.generated.resources.livetv_sports_match_chances
import nuvio.composeapp.generated.resources.livetv_sports_match_draw
import nuvio.composeapp.generated.resources.livetv_sports_match_earlier_meetings
import nuvio.composeapp.generated.resources.livetv_sports_match_form
import nuvio.composeapp.generated.resources.livetv_sports_match_info
import nuvio.composeapp.generated.resources.livetv_sports_match_lineups
import nuvio.composeapp.generated.resources.livetv_sports_match_referee
import nuvio.composeapp.generated.resources.livetv_sports_match_table
import nuvio.composeapp.generated.resources.livetv_sports_match_team_stats
import nuvio.composeapp.generated.resources.livetv_sports_match_venue
import nuvio.composeapp.generated.resources.livetv_sports_match_weather
import nuvio.composeapp.generated.resources.livetv_sports_match_win_probability
import nuvio.composeapp.generated.resources.livetv_sports_table_gd
import nuvio.composeapp.generated.resources.livetv_sports_table_l
import nuvio.composeapp.generated.resources.livetv_sports_table_p
import nuvio.composeapp.generated.resources.livetv_sports_table_pct
import nuvio.composeapp.generated.resources.livetv_sports_table_pts
import nuvio.composeapp.generated.resources.livetv_sports_table_w
import nuvio.composeapp.generated.resources.sports_roster_top_players
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/*
 * The bottom of a game's page: form, earlier meetings, match info and the table before it
 * starts; team stats, top performers (or line-ups) and win probability once it's on. A panel only
 * shows when the feed has something for it.
 */

internal fun LazyListScope.gameExtrasItems(ev: SportsEvent, x: GameExtras, sides: List<Side>, hideScores: Boolean) {
    val pre = ev.state == GameState.PRE
    val away = sides.firstOrNull { !it.home }
    val home = sides.firstOrNull { it.home }
    if (!pre && x.stats.isNotEmpty() && !hideScores) item(key = "x:stats") { Panel(stringResource(Res.string.livetv_sports_match_team_stats)) { StatsPanel(x, away, home) } }
    if (!pre && (x.performers.isNotEmpty() || x.standouts.isNotEmpty()) && !hideScores) item(key = "x:lead") {
        Panel(stringResource(Res.string.sports_roster_top_players)) { SportsTopPlayers(x, sides) }
    }
    if (x.lineups.isNotEmpty()) item(key = "x:lineups") { Panel(stringResource(Res.string.livetv_sports_match_lineups)) { LineupsPanel(x) } }
    if (!hideScores && x.form.isNotEmpty()) item(key = "x:form") { Panel(stringResource(Res.string.livetv_sports_match_form)) { FormPanel(x) } }
    if (!hideScores && x.meetings.isNotEmpty()) item(key = "x:meet") { Panel(stringResource(Res.string.livetv_sports_match_earlier_meetings)) { MeetingsPanel(x) } }
    if (x.hasOdds && !hideScores) item(key = "x:odds") { Panel(if (pre) stringResource(Res.string.livetv_sports_match_chances) else stringResource(Res.string.livetv_sports_match_win_probability)) { ChancePanel(x, away, home) } }
    if (!hideScores && x.table.isNotEmpty()) item(key = "x:table") { Panel(x.tableTitle ?: stringResource(Res.string.livetv_sports_match_table)) { TablePanel(x) } }
    if (x.hasMatchInfo) item(key = "x:info") { Panel(stringResource(Res.string.livetv_sports_match_info)) { InfoPanel(x) } }
}

/** One tab on a game's page: its name and what it shows. */
internal class GameTab(val title: String, val content: @Composable () -> Unit)

/**
 * The game page's tabs from the feed's extras (only those with something in them). Before kick-off:
 * head to head and form, the table, chances, match info, line-ups. Once it's on: stats (with the
 * top performers), line-ups, the table, win chance, match info, head to head.
 */
internal fun gameExtrasTabs(
    ev: SportsEvent,
    x: GameExtras,
    sides: List<Side>,
    hideScores: Boolean,
    statsTabTitle: String = "Stats",
    lineupsTabTitle: String = "Line-ups",
    headToHeadTabTitle: String = "Head to Head",
    formTabTitle: String = "Form",
    chancesTabTitle: String = "Chances",
    winChanceTabTitle: String = "Win Chance",
    tableTabTitle: String = "Table",
    matchInfoTabTitle: String = "Match Info",
): List<GameTab> {
    val pre = ev.state == GameState.PRE
    val away = sides.firstOrNull { !it.home }
    val home = sides.firstOrNull { it.home }
    val stats = if (!pre && !hideScores && (x.stats.isNotEmpty() || x.performers.isNotEmpty() || x.standouts.isNotEmpty())) GameTab(statsTabTitle) {
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s10)) {
            if (x.stats.isNotEmpty()) Panel(stringResource(Res.string.livetv_sports_match_team_stats)) { StatsPanel(x, away, home) }
            if (x.performers.isNotEmpty() || x.standouts.isNotEmpty()) Panel(stringResource(Res.string.sports_roster_top_players)) { SportsTopPlayers(x, sides) }
        }
    } else null
    val lineups = if (x.lineups.isNotEmpty()) GameTab(lineupsTabTitle) { Panel(stringResource(Res.string.livetv_sports_match_lineups)) { LineupsPanel(x) } } else null
    val h2h = if (!hideScores && (x.form.isNotEmpty() || x.meetings.isNotEmpty())) GameTab(if (x.meetings.isNotEmpty()) headToHeadTabTitle else formTabTitle) {
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s10)) {
            if (x.form.isNotEmpty()) Panel(stringResource(Res.string.livetv_sports_match_form)) { FormPanel(x) }
            if (x.meetings.isNotEmpty()) Panel(stringResource(Res.string.livetv_sports_match_earlier_meetings)) { MeetingsPanel(x) }
        }
    } else null
    val chance = if (x.hasOdds && !hideScores) GameTab(if (pre) chancesTabTitle else winChanceTabTitle) { Panel(if (pre) stringResource(Res.string.livetv_sports_match_chances) else stringResource(Res.string.livetv_sports_match_win_probability)) { ChancePanel(x, away, home) } } else null
    val table = if (!hideScores && x.table.isNotEmpty()) GameTab(tableTabTitle) { Panel(x.tableTitle ?: stringResource(Res.string.livetv_sports_match_table)) { TablePanel(x) } } else null
    val info = if (x.hasMatchInfo) GameTab(matchInfoTabTitle) { Panel(stringResource(Res.string.livetv_sports_match_info)) { InfoPanel(x) } } else null
    return if (pre) listOfNotNull(h2h, table, chance, info, lineups)
    else listOfNotNull(stats, lineups, table, chance, info, h2h)
}

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier.fillMaxWidth().clip(tokens.shapes.card).background(tokens.colors.surface).padding(NuvioTokens.Space.s12),
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, fontWeight = FontWeight.Black)
        content()
    }
}

@Composable
internal fun StatsPanel(x: GameExtras, away: Side?, home: Side?) {
    val tokens = MaterialTheme.nuvio
    val ac = teamColor(away?.team)
    val hc = teamColor(home?.team)
    x.stats.forEach { st ->
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2)) {
            Row {
                Text(st.away, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp))
                Text(st.label, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(st.home, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp), textAlign = TextAlign.End)
            }
            val a = st.awayValue ?: 0.0
            val h = st.homeValue ?: 0.0
            val total = (a + h).takeIf { it > 0 } ?: 1.0
            Row(modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))) {
                Box(Modifier.weight((a / total).toFloat().coerceAtLeast(0.02f)).fillMaxHeight().background(ac))
                Box(Modifier.weight((h / total).toFloat().coerceAtLeast(0.02f)).fillMaxHeight().background(hc))
            }
        }
    }
}

@Composable
internal fun LineupsPanel(x: GameExtras) {
    val tokens = MaterialTheme.nuvio
    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12)) {
        x.lineups.forEach { l ->
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2)) {
                Text(l.team + (l.formation?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelMedium, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                l.players.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
internal fun FormSquare(r: Char, size: androidx.compose.ui.unit.Dp = 14.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(3.dp)).background(
            when (r) { 'W' -> Color(0xFF2E9E5B); 'L' -> Color(0xFFC0392B); else -> Color(0xFF5A5F6E) }
        ),
        contentAlignment = Alignment.Center,
    ) {
        // Letter sized to the square, so small squares show a whole, readable W / L / D.
        val letter = (size.value * 0.68f).sp
        Text(
            r.toString(),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = letter, lineHeight = letter, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun FormPanel(x: GameExtras) {
    val tokens = MaterialTheme.nuvio
    x.form.forEach { f ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
            Text(f.team, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { f.results.forEach { FormSquare(it.firstOrNull() ?: '-') } }
        }
    }
}

@Composable
private fun MeetingsPanel(x: GameExtras) {
    val tokens = MaterialTheme.nuvio
    x.meetings.forEach { m ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
            Text(m.dateMs?.let { SportsDates.longDateLabel(it) } ?: "", style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, modifier = Modifier.width(88.dp))
            Text(m.text, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChancePanel(x: GameExtras, away: Side?, home: Side?) {
    val tokens = MaterialTheme.nuvio
    val a = x.awayWin ?: 0.0
    val h = x.homeWin ?: 0.0
    val d = x.draw ?: 0.0
    val total = (a + h + d).takeIf { it > 0 } ?: 100.0
    Row {
        Text("${away?.team?.abbr ?: stringResource(Res.string.livetv_network_location_away)} ${a.roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (d > 0.5) Text("${stringResource(Res.string.livetv_sports_match_draw)} ${d.roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Text("${home?.team?.abbr ?: stringResource(Res.string.livetv_network_location_home)} ${h.roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
    Row(modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
        Box(Modifier.weight((a / total).toFloat().coerceAtLeast(0.02f)).fillMaxHeight().background(teamColor(away?.team)))
        if (d > 0.5) Box(Modifier.weight((d / total).toFloat().coerceAtLeast(0.02f)).fillMaxHeight().background(tokens.colors.neutral))
        Box(Modifier.weight((h / total).toFloat().coerceAtLeast(0.02f)).fillMaxHeight().background(teamColor(home?.team)))
    }
    if (x.winHistory.size > 2) {
        // The home team's chance through the game, as thin bars oldest to newest.
        Row(modifier = Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            x.winHistory.forEach { p ->
                Box(Modifier.weight(1f).fillMaxHeight(p.coerceIn(0.05f, 1f)).background(teamColor(home?.team).copy(alpha = 0.7f)))
            }
        }
    }
}

@Composable
private fun TablePanel(x: GameExtras) {
    val tokens = MaterialTheme.nuvio
    // The heads behind the code, in the phone's language; without a code the stored list shows.
    val heads = when (x.tableHeadCode) {
        "soccer" -> listOf(stringResource(Res.string.livetv_sports_table_p), stringResource(Res.string.livetv_sports_table_gd), stringResource(Res.string.livetv_sports_table_pts))
        "us" -> listOf(stringResource(Res.string.livetv_sports_table_w), stringResource(Res.string.livetv_sports_table_l), stringResource(Res.string.livetv_sports_table_pct))
        else -> x.tableHead
    }
    Row {
        Text("", modifier = Modifier.width(28.dp))
        Text("", modifier = Modifier.weight(1f))
        heads.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, modifier = Modifier.width(44.dp), textAlign = TextAlign.End) }
    }
    x.table.forEach { r ->
        r.group?.let { g ->
            Text(g.uppercase(), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, fontWeight = FontWeight.Black,
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.pos, style = MaterialTheme.typography.labelMedium, color = tokens.colors.textMuted, modifier = Modifier.width(28.dp))
            Text(r.team, style = MaterialTheme.typography.bodyMedium, color = if (r.mine) tokens.colors.accent else tokens.colors.textPrimary, fontWeight = if (r.mine) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            listOf(r.a, r.b, r.c).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textSecondary, modifier = Modifier.width(44.dp), textAlign = TextAlign.End) }
        }
    }
}

@Composable
private fun InfoPanel(x: GameExtras) {
    val tokens = MaterialTheme.nuvio
    listOfNotNull(
        x.venue?.let { stringResource(Res.string.livetv_sports_match_venue) to listOfNotNull(it, x.city).joinToString(", ") },
        x.tempF?.let { stringResource(Res.string.livetv_sports_match_weather) to "$it°F" + (x.conditions?.let { c -> " · $c" } ?: "") },
        x.referee?.let { stringResource(Res.string.livetv_sports_match_referee) to it },
        x.attendance?.let { stringResource(Res.string.livetv_sports_match_attendance) to it.toString() },
    ).forEach { (k, v) ->
        Row {
            Text(k, style = MaterialTheme.typography.labelMedium, color = tokens.colors.textMuted, modifier = Modifier.width(96.dp))
            Text(v, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
