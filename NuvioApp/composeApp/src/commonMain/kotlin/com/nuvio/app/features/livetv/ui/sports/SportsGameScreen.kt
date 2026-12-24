package com.nuvio.app.features.livetv.ui.sports

import com.nuvio.app.features.livetv.ui.liveTvSideInsets
import com.nuvio.app.features.livetv.ui.localizedGuideTitle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.ui.draw.rotate
import com.nuvio.app.features.livetv.multiview.isMultiviewSupported
import com.nuvio.app.features.livetv.sports.SportsDates
import com.nuvio.app.features.livetv.sports.SportsFollows
import com.nuvio.app.features.livetv.sports.SportsEventListings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.BackupOrder
import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.parental.ParentalControls
import com.nuvio.app.features.livetv.sports.ChannelMatch
import com.nuvio.app.features.livetv.sports.MatchReason
import com.nuvio.app.features.livetv.sports.VideoKind
import com.nuvio.app.features.livetv.sports.text
import com.nuvio.app.features.livetv.sports.videoKindText
import com.nuvio.app.features.livetv.sports.SportsAddonSource
import com.nuvio.app.features.livetv.sports.ChannelRegions
import com.nuvio.app.features.livetv.sports.GameExtras
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.SportsLive
import com.nuvio.app.features.livetv.sports.LeagueKind
import com.nuvio.app.features.livetv.sports.ScoringPlay
import com.nuvio.app.features.livetv.sports.Side
import com.nuvio.app.features.livetv.sports.Sport
import com.nuvio.app.features.livetv.sports.ChannelPickerSearchResult
import com.nuvio.app.features.livetv.sports.channelPickerSearchResults
import com.nuvio.app.features.livetv.sports.SportsAutoplay
import com.nuvio.app.features.livetv.sports.SportsCatalog
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.SportsPlayer
import com.nuvio.app.features.livetv.sports.SportsChannelRowInfo
import androidx.compose.ui.draw.alpha
import com.nuvio.app.features.livetv.sports.ChannelNameTags
import com.nuvio.app.features.livetv.sports.bestChannelKey
import com.nuvio.app.features.livetv.sports.sportsCheckCounts
import com.nuvio.app.features.livetv.sports.tier
import com.nuvio.app.features.livetv.sports.rateBadge
import com.nuvio.app.features.livetv.sports.measured
import nuvio.composeapp.generated.resources.sports_channel_best
import nuvio.composeapp.generated.resources.sports_checks_all_working
import nuvio.composeapp.generated.resources.sports_checks_some_working
import nuvio.composeapp.generated.resources.sports_checks_of_working
import nuvio.composeapp.generated.resources.sports_checks_checking
import nuvio.composeapp.generated.resources.sports_checks_recheck
import nuvio.composeapp.generated.resources.sports_checks_not_checked
import nuvio.composeapp.generated.resources.sports_checks_just_now
import nuvio.composeapp.generated.resources.sports_checks_minutes_ago
import nuvio.composeapp.generated.resources.sports_checks_hours_ago
import com.nuvio.app.features.livetv.sports.SportsMatcher
import com.nuvio.app.features.livetv.sports.SportsQualitySource
import com.nuvio.app.features.livetv.sports.sportsFeedFailures
import com.nuvio.app.features.livetv.sports.sportsFailedChannelRows
import com.nuvio.app.features.livetv.sports.sportsGameChannelRows
import com.nuvio.app.features.livetv.sports.sportsQualityWithChannelChecks
import com.nuvio.app.features.livetv.sports.SportsRecordings
import com.nuvio.app.features.livetv.sports.SportsRepository
import com.nuvio.app.features.livetv.sports.SportsVideos
import com.nuvio.app.features.livetv.sports.SportsWatchRules
import com.nuvio.app.features.livetv.sports.Standings
import com.nuvio.app.features.livetv.sports.TeamInfo
import com.nuvio.app.features.livetv.sports.probe.SportsChannelChecks
import com.nuvio.app.features.livetv.sports.probe.SportsProbeResult
import com.nuvio.app.features.livetv.sports.probe.SportsProbeStatus
import com.nuvio.app.features.livetv.sports.probe.sportsProbeSupported
import com.nuvio.app.features.livetv.ui.ChannelLogo
import com.nuvio.app.features.livetv.ui.GameSourceOrderButton
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.sports_roster_players
import nuvio.composeapp.generated.resources.livetv_sports_fix_channel
import nuvio.composeapp.generated.resources.livetv_sports_find_channels
import nuvio.composeapp.generated.resources.livetv_sports_finding_channels
import nuvio.composeapp.generated.resources.livetv_sports_find_channels_help
import nuvio.composeapp.generated.resources.livetv_sports_find_channels_none
import nuvio.composeapp.generated.resources.livetv_sports_find_channels_error
import nuvio.composeapp.generated.resources.livetv_sports_find_channels_updated
import nuvio.composeapp.generated.resources.livetv_sports_game_gone
import nuvio.composeapp.generated.resources.livetv_sports_latest_scoring
import nuvio.composeapp.generated.resources.livetv_sports_match_timeline
import nuvio.composeapp.generated.resources.livetv_sports_maybe
import nuvio.composeapp.generated.resources.livetv_sports_moment_assist
import nuvio.composeapp.generated.resources.livetv_sports_moment_goal
import nuvio.composeapp.generated.resources.livetv_sports_moment_unassisted
import nuvio.composeapp.generated.resources.livetv_sports_no_channels
import nuvio.composeapp.generated.resources.livetv_sports_not_this_channel
import nuvio.composeapp.generated.resources.livetv_sports_open_multiview
import nuvio.composeapp.generated.resources.livetv_sports_pick_channel
import nuvio.composeapp.generated.resources.livetv_sports_play_score
import nuvio.composeapp.generated.resources.livetv_sports_record
import nuvio.composeapp.generated.resources.livetv_sports_remind
import nuvio.composeapp.generated.resources.livetv_sports_reminded
import nuvio.composeapp.generated.resources.livetv_sports_showing_it
import nuvio.composeapp.generated.resources.livetv_sports_used_backup
import nuvio.composeapp.generated.resources.livetv_sports_watch_on
import nuvio.composeapp.generated.resources.livetv_sports_watch_live_channel
import nuvio.composeapp.generated.resources.livetv_sports_your_pick
import nuvio.composeapp.generated.resources.livetv_sports_quality_measured
import nuvio.composeapp.generated.resources.livetv_sports_quality_reported
import nuvio.composeapp.generated.resources.livetv_sports_quality_reported_format
import nuvio.composeapp.generated.resources.livetv_sports_quality_saved
import nuvio.composeapp.generated.resources.livetv_watch_from_start
import nuvio.composeapp.generated.resources.sports_channel_check_available
import nuvio.composeapp.generated.resources.sports_channel_check_checking
import nuvio.composeapp.generated.resources.sports_channel_check_protected
import nuvio.composeapp.generated.resources.sports_channel_check_unavailable
import nuvio.composeapp.generated.resources.sports_channel_check_unverified
import nuvio.composeapp.generated.resources.sports_channel_preview_action
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.action_play
import nuvio.composeapp.generated.resources.iptv_rec_watch
import nuvio.composeapp.generated.resources.iptv_search_show_more
import nuvio.composeapp.generated.resources.iptv_sports_add_playlist_hint
import nuvio.composeapp.generated.resources.iptv_sports_catchup_from_start
import nuvio.composeapp.generated.resources.iptv_sports_channel_name
import nuvio.composeapp.generated.resources.iptv_sports_channel_not_used
import nuvio.composeapp.generated.resources.iptv_sports_guide_listing_ended
import nuvio.composeapp.generated.resources.iptv_sports_guide_not_in_guide
import nuvio.composeapp.generated.resources.iptv_sports_guide_on_now
import nuvio.composeapp.generated.resources.iptv_sports_guide_on_now_listed_at
import nuvio.composeapp.generated.resources.iptv_sports_guide_showing_now
import nuvio.composeapp.generated.resources.iptv_sports_guide_shows_at
import nuvio.composeapp.generated.resources.iptv_sports_guide_something_else_now
import nuvio.composeapp.generated.resources.iptv_sports_hold_channel_for_more
import nuvio.composeapp.generated.resources.iptv_sports_just_this_game
import nuvio.composeapp.generated.resources.iptv_sports_live
import nuvio.composeapp.generated.resources.iptv_sports_looking_for_replays
import nuvio.composeapp.generated.resources.iptv_sports_looking_through_channels
import nuvio.composeapp.generated.resources.iptv_sports_maybe_label
import nuvio.composeapp.generated.resources.iptv_sports_no_channel_for_game
import nuvio.composeapp.generated.resources.iptv_sports_no_games_known
import nuvio.composeapp.generated.resources.iptv_sports_no_replay_in_addons
import nuvio.composeapp.generated.resources.iptv_sports_no_replay_in_sports_addons
import nuvio.composeapp.generated.resources.iptv_sports_none_for_game
import nuvio.composeapp.generated.resources.mgp_catchup_from
import nuvio.composeapp.generated.resources.mgp_full_replay
import nuvio.composeapp.generated.resources.mgp_get_nuvio_sports
import nuvio.composeapp.generated.resources.mgp_no_replays
import nuvio.composeapp.generated.resources.mgp_recorded_on
import nuvio.composeapp.generated.resources.mgp_tag_recorded
import nuvio.composeapp.generated.resources.mgp_your_recording
import nuvio.composeapp.generated.resources.iptv_sports_open
import nuvio.composeapp.generated.resources.iptv_sports_opening_video
import nuvio.composeapp.generated.resources.iptv_sports_period_halves
import nuvio.composeapp.generated.resources.iptv_sports_period_innings
import nuvio.composeapp.generated.resources.iptv_sports_period_periods
import nuvio.composeapp.generated.resources.iptv_sports_period_quarters
import nuvio.composeapp.generated.resources.iptv_sports_period_total
import nuvio.composeapp.generated.resources.iptv_sports_pick_channel_for_game
import nuvio.composeapp.generated.resources.iptv_sports_pick_network_or_team
import nuvio.composeapp.generated.resources.iptv_sports_play_full_replay
import nuvio.composeapp.generated.resources.livetv_sports_play_kind
import nuvio.composeapp.generated.resources.iptv_sports_postponed
import nuvio.composeapp.generated.resources.iptv_sports_record_for
import nuvio.composeapp.generated.resources.iptv_sports_recording_set_badge
import nuvio.composeapp.generated.resources.iptv_sports_region_all
import nuvio.composeapp.generated.resources.iptv_sports_region_channels_count
import nuvio.composeapp.generated.resources.iptv_sports_region_hint
import nuvio.composeapp.generated.resources.iptv_sports_replay_condensed
import nuvio.composeapp.generated.resources.iptv_sports_replay_full_game
import nuvio.composeapp.generated.resources.iptv_sports_replay_official
import nuvio.composeapp.generated.resources.iptv_sports_replays_added_later
import nuvio.composeapp.generated.resources.iptv_sports_replays_from_addons
import nuvio.composeapp.generated.resources.iptv_sports_replays_heading
import nuvio.composeapp.generated.resources.iptv_sports_right_channel
import nuvio.composeapp.generated.resources.iptv_sports_saved_game_on_channel
import nuvio.composeapp.generated.resources.iptv_sports_saved_games_use_channel
import nuvio.composeapp.generated.resources.iptv_sports_saved_league_events
import nuvio.composeapp.generated.resources.iptv_sports_score_alerts
import nuvio.composeapp.generated.resources.iptv_sports_score_alerts_notice
import nuvio.composeapp.generated.resources.iptv_sports_score_alerts_off
import nuvio.composeapp.generated.resources.iptv_sports_score_alerts_on
import nuvio.composeapp.generated.resources.iptv_sports_showing_it_label
import nuvio.composeapp.generated.resources.iptv_sports_shown_on_channels
import nuvio.composeapp.generated.resources.iptv_sports_tab_fight_card
import nuvio.composeapp.generated.resources.iptv_sports_tab_leaderboard
import nuvio.composeapp.generated.resources.iptv_sports_tab_matches
import nuvio.composeapp.generated.resources.iptv_sports_tab_results
import nuvio.composeapp.generated.resources.iptv_sports_use_channel_for_more
import nuvio.composeapp.generated.resources.iptv_sports_video_cant_play
import nuvio.composeapp.generated.resources.iptv_sports_win_chance_short
import nuvio.composeapp.generated.resources.iptv_sports_yes_every_game
import nuvio.composeapp.generated.resources.iptv_sports_yes_every_league_event
import nuvio.composeapp.generated.resources.livetv_sports
import nuvio.composeapp.generated.resources.livetv_sports_channels_from
import nuvio.composeapp.generated.resources.livetv_sports_follow
import nuvio.composeapp.generated.resources.livetv_sports_following
import nuvio.composeapp.generated.resources.livetv_sports_match_chances
import nuvio.composeapp.generated.resources.livetv_sports_match_form
import nuvio.composeapp.generated.resources.livetv_sports_match_head_to_head
import nuvio.composeapp.generated.resources.livetv_sports_match_info_title
import nuvio.composeapp.generated.resources.livetv_sports_match_lineups
import nuvio.composeapp.generated.resources.livetv_sports_match_overview
import nuvio.composeapp.generated.resources.livetv_sports_match_stats
import nuvio.composeapp.generated.resources.livetv_sports_match_table
import nuvio.composeapp.generated.resources.livetv_sports_match_win_chance
import nuvio.composeapp.generated.resources.iptv_sports_network_no_guide_info
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * A game's page: who's playing and the score, the channels showing it (tap to play, long-press
 * to fix), record and remind, then the latest scoring and what else the feed has (stats,
 * leaders, form, the table, the venue, chances).
 */
@Composable
fun SportsGameScreen(
    eventId: String,
    onBack: () -> Unit,
    actions: SportsActions,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val tokens = MaterialTheme.nuvio
    val repo = SportsRepository
    LaunchedEffect(Unit) { repo.start(); repo.setViewing(true) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { repo.setViewing(false) } }
    val known by repo.listingKnown.collectAsStateWithLifecycle()
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val events by repo.events.collectAsStateWithLifecycle()
    // The row of the day's games at the top switches the page to another game (Back still leaves).
    var shownId by remember(eventId) { mutableStateOf(eventId) }
    val ev = remember(events, known, shownId) {
        events.firstOrNull { it.id == shownId } ?: known.firstOrNull { it.id == shownId } ?: repo.eventById(shownId)
    }
    Column(modifier = modifier.fillMaxSize().background(tokens.colors.background).statusBarsPadding().liveTvSideInsets()) {
        NuvioScreenHeader(
            title = ev?.let { SportsCatalog.league(it.leagueId)?.name } ?: stringResource(Res.string.livetv_sports),
            topPadding = MaterialTheme.nuvio.spacing.screenTop,
            onBack = onBack,
            modifier = Modifier.padding(horizontal = NuvioTokens.Space.s8),
        )
        if (ev == null) {
            EmptyNote(stringResource(Res.string.livetv_sports_game_gone))
        } else {
            androidx.compose.runtime.key(ev.id) {
                GameBody(ev, actions, active && lifecycleState.isAtLeast(Lifecycle.State.RESUMED), onPickGame = { shownId = it.id })
            }
        }
    }
    GameAlertsOffer()
}

// ------------------------------------------------------------------ what the guide says

/** How sure we are, from the guide, that tuning in now shows the game (the TV app's guide lines). */
internal enum class GuideKind { NOW, LATER, OTHER, UNKNOWN, ENDED }

/** One channel's guide line: a short [text] in its colour ([kind]) and, sometimes, what's on now ([detail]). */
internal class GuideLine(val kind: GuideKind, val text: String, val detail: String?)

/**
 * What [m]'s channel guide says about the game: on now, on later (and what's on until then),
 * something else on while the game is live, or no listing. [onNow]: the channel's programme on now.
 */
@Composable
private fun guideLine(ev: SportsEvent, m: ChannelMatch, onNow: EpgProgram?, now: Long, use24h: Boolean): GuideLine {
    val p = m.program
    val nowTitle = onNow?.title?.takeIf { it.isNotBlank() }
    fun differs(a: EpgProgram?, b: EpgProgram?) = a == null || b == null || a.startMs != b.startMs || a.title != b.title
    return when {
        p != null && now >= p.startMs && now < p.stopMs -> GuideLine(GuideKind.NOW, stringResource(Res.string.iptv_sports_guide_showing_now), p.title.takeIf { it.isNotBlank() })
        p != null && p.startMs > now -> {
            val at = com.nuvio.app.features.livetv.sports.clockText(p.startMs, use24h)
            val onNowTitle = nowTitle?.takeIf { differs(onNow, p) }
            if (ev.state == GameState.LIVE && onNowTitle != null) GuideLine(GuideKind.OTHER, stringResource(Res.string.iptv_sports_guide_something_else_now), stringResource(Res.string.iptv_sports_guide_on_now_listed_at, onNowTitle, at))
            else GuideLine(GuideKind.LATER, stringResource(Res.string.iptv_sports_guide_shows_at, at), onNowTitle?.let { stringResource(Res.string.iptv_sports_guide_on_now, it) })
        }
        p != null -> GuideLine(GuideKind.ENDED, stringResource(Res.string.iptv_sports_guide_listing_ended), nowTitle?.let { stringResource(Res.string.iptv_sports_guide_on_now, it) })
        nowTitle != null -> GuideLine(if (ev.state == GameState.LIVE) GuideKind.OTHER else GuideKind.UNKNOWN, stringResource(Res.string.iptv_sports_guide_not_in_guide), stringResource(Res.string.iptv_sports_guide_on_now, nowTitle))
        else -> GuideLine(GuideKind.UNKNOWN, stringResource(Res.string.iptv_sports_network_no_guide_info), null)
    }
}

@Composable
private fun guideColor(kind: GuideKind): Color = when (kind) {
    GuideKind.NOW -> Color(0xFF5FD38D)
    GuideKind.LATER -> MaterialTheme.nuvio.colors.accent
    GuideKind.OTHER -> Color(0xFFF0C36A)
    GuideKind.UNKNOWN, GuideKind.ENDED -> MaterialTheme.nuvio.colors.textMuted
}

// ------------------------------------------------------------------ the day's other games

/** The day's games in the same league (or the same sport when the league has only this one), for the row at the top. */
private fun stripGames(ev: SportsEvent, known: List<SportsEvent>, follows: SportsFollows, now: Long): List<SportsEvent> {
    val dayStart = SportsDates.dayOf(ev.startMs)
    val dayEnd = dayStart + 24 * 3_600_000L
    fun onDay(e: SportsEvent) = (e.startMs in dayStart until dayEnd) || e.id == ev.id
    val league = SportsEventListings.visibleKnown(known.filter { it.leagueId == ev.leagueId && onDay(it) }, follows, now)
    val list = if (league.size >= 2) league else {
        val sport = SportsCatalog.league(ev.leagueId)?.sport
        SportsEventListings.visibleKnown(known.filter { sport != null && SportsCatalog.league(it.leagueId)?.sport == sport && onDay(it) }, follows, now)
    }
    val withCurrent = if (list.any { it.id == ev.id }) list else list + ev
    return withCurrent.distinctBy { it.id }.sortedWith(compareBy<SportsEvent> { it.startMs }.thenBy { it.id }).take(30)
}

/** The row of the day's games across the top of a game page: the open one outlined, tap another to switch to it. */
@Composable
private fun GamesStrip(games: List<SportsEvent>, currentId: String, use24h: Boolean, hideScores: Boolean, onPick: (SportsEvent) -> Unit) {
    val tokens = MaterialTheme.nuvio
    val start = games.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    androidx.compose.foundation.lazy.LazyRow(
        state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0)),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        items(games, key = { "s:" + it.id }) { g ->
            val current = g.id == currentId
            val league = SportsCatalog.league(g.leagueId)
            val sides = g.ordered(league?.sport ?: Sport.OTHER)
            val showScore = g.hasScore && !hideScores
            val top = if (sides.size == 2) {
                val a = sides[0].team.abbr.ifBlank { sides[0].team.name.take(3).uppercase() }
                val b = sides[1].team.abbr.ifBlank { sides[1].team.name.take(3).uppercase() }
                // Same word as the game page headline: "v" where the home side comes first,
                // "at" where the away side does.
                val sep = if ((league?.sport ?: Sport.OTHER).homeFirst) "v" else "at"
                if (showScore) "$a ${sides[0].score ?: "–"}–${sides[1].score ?: "–"} $b" else "$a $sep $b"
            } else eventHeadline(g, league)
            val bottom = when (g.state) {
                GameState.LIVE -> if (showScore) stringResource(Res.string.iptv_sports_live) + " " + cornerStatus(g, use24h, hideScores) else stringResource(Res.string.iptv_sports_live)
                else -> cornerStatus(g, use24h, hideScores)
            }
            Column(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(max = 180.dp)
                    .clip(tokens.shapes.compactCard)
                    .background(if (current) tokens.colors.accent.copy(alpha = 0.2f) else tokens.colors.surface)
                    .border(if (current) 1.5.dp else 0.dp, if (current) tokens.colors.accent else Color.Transparent, tokens.shapes.compactCard)
                    .clickable(enabled = !current) { onPick(g) }
                    .padding(horizontal = NuvioTokens.Space.s10, vertical = NuvioTokens.Space.s6),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(top, style = MaterialTheme.typography.labelLarge, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(bottom, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = when (g.state) { GameState.LIVE -> SportsLiveRed; GameState.PRE -> tokens.colors.accent; else -> tokens.colors.textMuted })
            }
        }
    }
}

// ------------------------------------------------------------------ the page

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameBody(ev: SportsEvent, gameActions: SportsActions, active: Boolean, onPickGame: (SportsEvent) -> Unit) {
    val tokens = MaterialTheme.nuvio
    val repo = SportsRepository
    val settings by repo.settings.collectAsStateWithLifecycle()
    val follows by repo.follows.collectAsStateWithLifecycle()
    val allMatches by repo.matches.collectAsStateWithLifecycle()
    val matching by repo.matching.collectAsStateWithLifecycle()
    val known by repo.listingKnown.collectAsStateWithLifecycle()
    val schedules by SportsRecordings.scheduled.collectAsStateWithLifecycle()
    val hasChannels = LiveTvRepository.channels.collectAsStateWithLifecycle().value.isNotEmpty()
    val use24h = use24h()
    val now by produceState(LiveTvClock.nowMs()) { while (true) { value = LiveTvClock.nowMs(); delay(15_000) } }
    val haptics = LocalHapticFeedback.current
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val hide = settings.hideScores
    val showScore = ev.hasScore && !hide
    val gameMatches = allMatches[ev.id].orEmpty()
    val failureHistory by sportsFeedFailures.changes.collectAsStateWithLifecycle()
    val profileId by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val failedKeys = remember(failureHistory, profileId, now / 15_000L) {
        sportsFeedFailures.recentKeys(profileId, failureHistory)
    }
    val (failedMatches, matches) = remember(gameMatches, failedKeys) {
        if (failedKeys.isEmpty()) emptyList<ChannelMatch>() to gameMatches
        else gameMatches.partition { it.channel.key in failedKeys }
    }
    // Recording and "fix channel" work on your own playlists' channels, not on an addon's streams.
    val ownChannels = remember(gameMatches) { gameMatches.filter { it.channel.sourceId != SportsAddonSource.SOURCE_ID } }
    // Your sports addons (HighFly, StremVerse…): streams for this game, or replays once it's over.
    androidx.compose.runtime.DisposableEffect(ev.id, ev.state == GameState.POST) {
        repo.openGame(ev)
        onDispose { repo.closeGame(ev.id) }
    }
    val vodLooked = repo.vodMatches.collectAsStateWithLifecycle().value[ev.id]
    // Official highlights and condensed games (ESPN, NHL, MLB, YouTube) go in the same list.
    val official = repo.videoMatches.collectAsStateWithLifecycle().value[ev.id]
    val replays = remember(vodLooked, official, settings.showHighlights, settings.showCondensed) {
        SportsVideos.merge(vodLooked.orEmpty(), official.orEmpty(), settings.showHighlights, settings.showCondensed)
    }
    val videoScope = androidx.compose.runtime.rememberCoroutineScope()
    val vodAddons = repo.vodAddons.collectAsStateWithLifecycle().value[ev.id]
    val suggestNuvioSports by repo.suggestNuvioSports.collectAsStateWithLifecycle()
    // Watch it again (as on the TV): the full game from your channels' catch-up, and your own recording of it.
    val finished = ev.state == GameState.POST
    val catchups = remember(ownChannels, finished) { if (finished) ownChannels.filter { it.catchup }.distinctBy { it.channel.key }.take(3) else emptyList() }
    val recordedList by com.nuvio.app.features.livetv.record.LiveTvRecorder.recordings.collectAsStateWithLifecycle()
    val ownRecording = remember(recordedList, ev.id, finished) { if (finished) SportsRecordings.recordingFor(ev, recordedList) else null }
    val reminded = follows.reminders.any { it.eventId == ev.id }
    val recording = remember(schedules, ev.id) { SportsRecordings.forEvent(ev, schedules) }
    var askRecord by remember(ev.id) { mutableStateOf(false) }
    var fixing by remember(ev.id) { mutableStateOf(false) }
    var regionPick by remember { mutableStateOf(false) }
    var channelMenu by remember { mutableStateOf<ChannelMatch?>(null) }
    var teamSheet by remember { mutableStateOf<TeamInfo?>(null) }
    var moreReplays by remember(ev.id) { mutableStateOf(false) }
    var channelsOpen by remember(ev.id) { mutableStateOf(false) }
    val checkProfileId by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val latestActive by rememberUpdatedState(active)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun onVisibleGame() = latestActive && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    val listState = rememberLazyListState()
    var previewKey by remember(checkProfileId) { mutableStateOf<String?>(null) }
    var handingOff by remember { mutableStateOf(false) }
    val playbackScope = rememberCoroutineScope()
    fun handOffPlayback(action: () -> Unit) {
        if (handingOff) return
        handingOff = true
        previewKey = null
        playbackScope.launch {
            try {
                SportsChannelChecks.stopAndJoin(ev.id)
                stopSportsChannelPreview()
                if (onVisibleGame() && ProfileRepository.activeProfileId == checkProfileId) action()
            } finally {
                handingOff = false
            }
        }
    }
    val actions = gameActions.copy(
        onPlay = { channel, title ->
            handOffPlayback {
                // The player knows which game this is, even for a stream with no guide.
                SportsLive.picked.value = if (ev.state == GameState.POST) null else channel.key to ev.id
                gameActions.onPlay(channel, title)
            }
        },
        onPlayCatchup = { channel, programme -> handOffPlayback { gameActions.onPlayCatchup(channel, programme) } },
        onOpenMultiview = { handOffPlayback(gameActions.onOpenMultiview) },
    )
    val automaticChecks = sportsProbeSupported && settings.autoCheckChannels && ev.state != GameState.POST
    val canRecheckGame = sportsProbeSupported && (ev.state == GameState.PRE || ev.state == GameState.LIVE)
    val candidates = remember(allMatches[ev.id]) { allMatches[ev.id].orEmpty().map { it.channel }.distinctBy { it.key } }
    val checkEnabled = active && (automaticChecks || (canRecheckGame && candidates.isNotEmpty()))
    var checkGeneration by remember(lifecycle) { mutableIntStateOf(0) }
    fun visibleChannelKeys(): List<String> = listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
        (info.key as? String)?.takeIf { it.startsWith("c:") }?.removePrefix("c:")
    }
    val probeResults = if (checkEnabled) {
        DisposableEffect(ev.id, checkProfileId, lifecycle, automaticChecks) {
            var paused = !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) {
                    paused = true
                    SportsChannelChecks.close(ev.id)
                }
                if (event == Lifecycle.Event.ON_RESUME && paused) {
                    paused = false
                    checkGeneration++
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                SportsChannelChecks.close(ev.id)
            }
        }
        LaunchedEffect(ev.id, checkProfileId, candidates, settings.checkChannelsDuringPlayback, checkGeneration, automaticChecks) {
            if (onVisibleGame()) {
                SportsChannelChecks.open(ev.id, checkProfileId, candidates, settings.checkChannelsDuringPlayback)
                SportsChannelChecks.prioritize(ev.id, visibleChannelKeys())
            }
        }
        LaunchedEffect(ev.id, checkProfileId, checkGeneration) {
            if (onVisibleGame()) SportsChannelChecks.resume(ev.id)
        }
        LaunchedEffect(ev.id, checkProfileId, listState) {
            snapshotFlow { visibleChannelKeys() }.collect { keys ->
                SportsChannelChecks.prioritize(ev.id, keys)
            }
        }
        val results by SportsChannelChecks.results.collectAsStateWithLifecycle()
        results
    } else {
        emptyMap()
    }
    val mayRecheck = if (checkEnabled) SportsChannelChecks.canRecheck.collectAsStateWithLifecycle().value else false
    val plays = rememberScoringPlays(ev, hide)
    val extras = rememberGameExtras(ev, settings.scoreDelaySeconds)
    val tables by repo.standings.collectAsStateWithLifecycle()
    LaunchedEffect(ev.leagueId, ev.state) {
        if (!hide && league != null && repo.mayHaveTable(league)) runCatching { repo.standings(ev.leagueId) }
    }
    val qualityUpdates = remember { LiveTvPreferences.userState.map { it.channelQuality }.distinctUntilChanged() }
    val playbackQuality by qualityUpdates.collectAsStateWithLifecycle(LiveTvPreferences.userState.value.channelQuality)
    val channelQuality = remember(playbackQuality, probeResults) { sportsQualityWithChannelChecks(playbackQuality, probeResults) }
    val rankingChecks = remember(probeResults) {
        probeResults.filterValues { it.status == SportsProbeStatus.WORKING || it.status == SportsProbeStatus.UNAVAILABLE }
    }
    val liveSettings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val playlists by LiveTvPreferences.playlists.collectAsStateWithLifecycle()
    val playlistNames = remember(playlists, ownChannels) {
        buildMap {
            playlists.forEach { put(it.id, it.name) }
            ownChannels.forEach { m -> if (m.channel.sourceId !in this) put(m.channel.sourceId, m.channel.sourceName) }
        }
    }
    val gameAddons = remember(matches) {
        matches.map { it.channel }.filter(BackupOrder::isAddon).map { it.sourceName }.distinct()
    }
    val channelRanking = remember(liveSettings.backupGroupBy, liveSettings.backupSourceOrder, liveSettings.backupQualityOrder, liveSettings.backupGroupOrder) {
        BackupOrder.ranking(liveSettings)
    }
    val channelRows = remember(matches, channelQuality, settings.bestChannelFirst, channelRanking, checkEnabled, rankingChecks) {
        sportsGameChannelRows(matches, channelQuality, settings.bestChannelFirst, channelRanking,
            checks = rankingChecks.takeIf { checkEnabled })
    }
    val suggestedRows = remember(channelRows, failedMatches, channelQuality) {
        if (failedMatches.isEmpty()) channelRows else channelRows + sportsFailedChannelRows(failedMatches, channelQuality)
    }
    val bestKey = remember(suggestedRows, probeResults) { bestChannelKey(suggestedRows, probeResults) }
    val strip = remember(known, follows, ev.id, ev.leagueId, ev.startMs, now / 60_000L) { stripGames(ev, known, follows, now) }
    // What each channel's guide has on now (for its guide line), checked again every minute.
    val guideKeys = remember(suggestedRows) {
        suggestedRows.asSequence().map { it.match.channel }.filter { it.sourceId != SportsAddonSource.SOURCE_ID }
            .map { it.key }.sorted().toList()
    }
    val guideNow by produceState<Map<String, EpgProgram?>>(emptyMap(), guideKeys) {
        while (true) {
            value = runCatching { repo.nowAndNext(guideKeys).mapValues { it.value.now } }.getOrDefault(value)
            delay(60_000)
        }
    }
    val openingVideo = stringResource(Res.string.iptv_sports_opening_video)
    val videoCantPlay = stringResource(Res.string.iptv_sports_video_cant_play)
    fun playVideo(c: ChannelMatch) {
        if (!SportsVideos.needsResolving(c.channel)) actions.onPlay(c.channel, ev.title)
        else videoScope.launch {
            // NHL's and YouTube's videos are worked out when picked (a moment).
            NuvioToastController.show(openingVideo)
            val ch = runCatching { repo.playableVideo(c.channel) }.getOrNull()
            if (ch != null) actions.onPlay(ch, ev.title)
            else NuvioToastController.show(videoCantPlay)
        }
    }
    val overview: (@Composable () -> Unit)? = run {
        val hasPeriods = sides.size == 2 && showScore && sides.any { it.periods.isNotEmpty() } && (sport != Sport.RUGBY || periodsAddUp(sides))
        val hasResults = ev.standings.isNotEmpty() && !hide
        if (plays.isEmpty() && !hasPeriods && !hasResults) null else {
            @Composable {
                Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s10)) {
                    if (plays.isNotEmpty()) {
                        Text(stringResource(Res.string.livetv_sports_latest_scoring), style = MaterialTheme.typography.titleSmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold)
                        plays.asReversed().take(12).forEach { p -> PlayRow(p) }
                    }
                    if (hasPeriods) PeriodTable(sides, sport)
                    if (hasResults) {
                        Text(
                            when (sport) { Sport.TENNIS -> stringResource(Res.string.iptv_sports_tab_matches); Sport.FIGHTING -> stringResource(Res.string.iptv_sports_tab_fight_card); Sport.GOLF -> stringResource(Res.string.iptv_sports_tab_leaderboard); else -> stringResource(Res.string.iptv_sports_tab_results) },
                            style = MaterialTheme.typography.titleSmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold,
                        )
                        // A fight card's weight classes ("Middleweight") get room to be read.
                        val posWidth = if (ev.standings.any { it.pos.length > 4 }) 96.dp else 44.dp
                        ev.standings.forEach { st ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = NuvioTokens.Space.s2), verticalAlignment = Alignment.CenterVertically) {
                                Text(st.pos, style = MaterialTheme.typography.labelMedium, color = if (st.pos == "LIVE") SportsLiveRed else tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(posWidth).padding(end = 6.dp))
                                Text(st.name, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                st.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textSecondary) }
                            }
                        }
                    }
                }
            }
        }
    }
    val incidents = if (!hide && ev.state != GameState.PRE) extras?.incidents.orEmpty() else emptyList()
    val timeline = if (incidents.isNotEmpty()) GameTab(stringResource(Res.string.livetv_sports_match_timeline)) { } else null
    val tabs = listOfNotNull(overview?.let { GameTab(stringResource(Res.string.livetv_sports_match_overview), it) }, timeline) +
        (extras?.let {
            gameExtrasTabs(
                ev, it, sides, hide,
                statsTabTitle = stringResource(Res.string.livetv_sports_match_stats),
                lineupsTabTitle = stringResource(Res.string.livetv_sports_match_lineups),
                headToHeadTabTitle = stringResource(Res.string.livetv_sports_match_head_to_head),
                formTabTitle = stringResource(Res.string.livetv_sports_match_form),
                chancesTabTitle = stringResource(Res.string.livetv_sports_match_chances),
                winChanceTabTitle = stringResource(Res.string.livetv_sports_match_win_chance),
                tableTabTitle = stringResource(Res.string.livetv_sports_match_table),
                matchInfoTabTitle = stringResource(Res.string.livetv_sports_match_info_title),
            )
        } ?: emptyList())
    var tabName by remember(ev.id) { mutableStateOf<String?>(null) }
    val tab = tabs.firstOrNull { it.title == tabName } ?: tabs.firstOrNull()
    val previewSupported = isMultiviewSupported && ev.state != GameState.POST
    fun mayPreview(channel: LiveChannel): Boolean = previewSupported &&
        SportsChannelChecks.mayPreview(ev.id, checkProfileId, channel)
    val previewChannel = previewKey?.let { key -> candidates.firstOrNull { it.key == key } }
    val previewPermitted = if (previewChannel != null) {
        val user by LiveTvPreferences.userState.collectAsStateWithLifecycle()
        val unlocked by ParentalControls.unlocked.collectAsStateWithLifecycle()
        val rules = remember(user, liveSettings, settings, unlocked) {
            SportsWatchRules(user, liveSettings, settings, emptySet(), unlocked)
        }
        rules.permits(previewChannel) && mayPreview(previewChannel)
    } else false
    val canShowPreview = previewChannel != null && previewPermitted
    LaunchedEffect(canShowPreview) {
        if (canShowPreview) listState.scrollToItem(if (strip.size >= 2) 3 else 2)
        else if (previewKey != null) previewKey = null
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = NuvioTokens.Space.s16, end = NuvioTokens.Space.s16, bottom = nuvioSafeBottomPadding(NuvioTokens.Space.s24)),
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s10),
    ) {
        // ---- the day's games in this league
        if (strip.size >= 2) {
            item(key = "strip") { GamesStrip(strip, ev.id, use24h, hide, onPickGame) }
        }
        // ---- the scoreboard, in the teams' colours
        item(key = "head") {
            Scoreboard(ev, sides, follows, tables, extras, gameMatches, now, use24h, hide, onTeam = { teamSheet = it })
        }
        // ---- Watch (or play the replay), Multiview, and the game's other actions
        item(key = "actions") {
            Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
                val firstChannel = matches.firstOrNull() ?: gameMatches.firstOrNull()
                val firstReplay = replays.firstOrNull()
                val main: Pair<String, () -> Unit>? = when {
                    ev.state == GameState.POST && firstReplay != null -> (when (val kind = (firstReplay.how as? MatchReason.Video)?.kind) {
                        VideoKind.FULL_GAME, VideoKind.REPLAY -> stringResource(Res.string.iptv_sports_play_full_replay)
                        null -> stringResource(Res.string.livetv_sports_play_kind, firstReplay.how.englishText().substringBefore(" · ").lowercase())
                        else -> stringResource(Res.string.livetv_sports_play_kind, videoKindText(kind).lowercase())
                    }) to { playVideo(firstReplay) }
                    ev.state != GameState.POST && firstChannel != null -> stringResource(Res.string.iptv_rec_watch) to { SportsAutoplay.watch(ev, actions, matches.ifEmpty { gameMatches }) }
                    else -> null
                }
                if (ev.state == GameState.LIVE && showScore && sides.size == 2 && settings.pinnedScores != false) {
                    val pinned by SportsLive.pins.collectAsStateWithLifecycle()
                    val selected = ev.id in pinned.visible(profileId, settings)
                    androidx.compose.material3.TextButton(onClick = { SportsLive.toggleScore(profileId, ev.id) }) {
                        Text(if (selected) "Unpin score" else "Pin score during playback")
                    }
                }
                if (main != null || (isMultiviewSupported && ev.state == GameState.LIVE)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8), verticalAlignment = Alignment.CenterVertically) {
                        if (main != null) {
                            Row(
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).clip(tokens.shapes.compactCard).background(tokens.colors.accent).clickable(onClick = main.second),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = tokens.colors.onAccent, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(NuvioTokens.Space.s6))
                                Text(main.first, style = MaterialTheme.typography.titleSmall, color = tokens.colors.onAccent, fontWeight = FontWeight.Bold)
                            }
                        } else Spacer(Modifier.weight(1f))
                        if (isMultiviewSupported && ev.state == GameState.LIVE) {
                            Box(
                                modifier = Modifier.size(48.dp).clip(tokens.shapes.compactCard).background(tokens.colors.surface).clickable(onClickLabel = stringResource(Res.string.livetv_sports_open_multiview), onClick = actions.onOpenMultiview),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Filled.GridView, contentDescription = stringResource(Res.string.livetv_sports_open_multiview), tint = tokens.colors.textPrimary) }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
                    if (previewSupported && channelRows.isNotEmpty()) {
                        Chip(
                            label = stringResource(Res.string.sports_channel_preview_action),
                            selected = previewKey != null,
                            onClick = {
                                previewKey = channelRows.asSequence().map { it.match.channel }
                                    .firstOrNull(::mayPreview)?.key
                            },
                        )
                    }
                    if (ev.state == GameState.POST) {
                        FinishedGameLiveChannelAction(ev, now, gameMatches, hasChannels, actions.onPlay)
                    }
                    if (ev.state != GameState.POST && ev.hasTime) {
                        Chip(label = stringResource(if (reminded) Res.string.livetv_sports_reminded else Res.string.livetv_sports_remind), selected = reminded, onClick = { repo.toggleReminder(ev) })
                    }
                    // Score alerts for just this game (its scores and the final result), when its teams aren't followed.
                    if ((ev.state == GameState.PRE || ev.state == GameState.LIVE) && ev.sides.size == 2 && !hide && !repo.alertsFromFollows(ev, follows)) {
                        val alertsOn = follows.alertGames.any { it.eventId == ev.id }
                        val alertsOffToast = stringResource(Res.string.iptv_sports_score_alerts_off)
                        val alertsNoticeToast = stringResource(Res.string.iptv_sports_score_alerts_notice)
                        Chip(label = if (alertsOn) stringResource(Res.string.iptv_sports_score_alerts_on) else stringResource(Res.string.iptv_sports_score_alerts), selected = alertsOn, onClick = {
                            repo.toggleGameAlerts(ev)
                            NuvioToastController.show(if (alertsOn) alertsOffToast else alertsNoticeToast)
                        })
                    }
                    if (ev.state != GameState.POST && ev.hasTime && hasChannels && ownChannels.isNotEmpty()) {
                        Chip(
                            label = if (recording != null) stringResource(Res.string.iptv_sports_recording_set_badge) else stringResource(Res.string.livetv_sports_record),
                            selected = recording != null,
                            onClick = { if (recording != null) SportsRecordings.cancel(ev) else askRecord = true },
                        )
                    }
                    if (hasChannels) Chip(label = stringResource(Res.string.livetv_sports_fix_channel), selected = false, onClick = { fixing = true })
                    if (league != null && repo.mayHaveTable(league)) Chip(label = stringResource(Res.string.livetv_sports_match_table), selected = false, onClick = { actions.onOpenLeague(league) })
                    if (gameMatches.size > 1) {
                        Chip(label = "🌐 " + stringResource(ChannelRegions.shortName(settings.channelRegion)), selected = settings.channelRegion.isNotBlank(), onClick = { regionPick = true })
                    }
                }
            }
        }
        if (canShowPreview && previewChannel != null) {
            stickyHeader(key = "preview") {
                SportsChannelPreview(
                    eventId = ev.id,
                    channel = previewChannel,
                    active = active,
                    mayPlayChannel = ::mayPreview,
                    onFullscreen = { actions.onPlay(previewChannel, ev.title) },
                    onClose = { previewKey = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        // ---- a finished game: replays and highlights first
        if (ev.state == GameState.POST) {
            val againCount = replays.size + catchups.size + (if (ownRecording != null) 1 else 0)
            item(key = "replays-h") { SectionHeading(stringResource(Res.string.iptv_sports_replays_heading), if (againCount > 0) againCount.toString() else null) }
            // The full game from a channel's catch-up first (from its start), as on the TV.
            items(catchups, key = { "cu:" + it.channel.key }) { m ->
                val minutes = ((ev.endMs ?: (ev.startMs + (league?.minutes ?: 120) * 60_000L)) - ev.startMs) / 60_000L
                AgainRow(
                    title = stringResource(Res.string.mgp_full_replay),
                    subtitle = listOf(stringResource(Res.string.mgp_catchup_from, m.channel.name), hoursMinutes(minutes * 60)).joinToString(" · "),
                    tag = stringResource(Res.string.iptv_sports_replay_full_game), full = true, sides = sides,
                    onPlay = { actions.onPlayCatchup(m.channel, catchupProgram(ev, m)) },
                )
            }
            if (replays.isNotEmpty()) {
                val shown = if (moreReplays) replays else replays.take(4)
                items(shown, key = { "r:" + it.channel.key }) { m -> ReplayRow(m, sides, onPlay = { playVideo(m) }) }
                if (replays.size > 4 && !moreReplays) {
                    item(key = "replays-more") {
                        Text(
                            stringResource(Res.string.iptv_search_show_more, replays.size - 4),
                            style = MaterialTheme.typography.labelLarge, color = tokens.colors.accent, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(NuvioTokens.Radius.sm)).clickable { moreReplays = true }.padding(horizontal = NuvioTokens.Space.s4, vertical = NuvioTokens.Space.s10),
                        )
                    }
                }
            }
            // Your own recording of the game.
            ownRecording?.let { rec ->
                item(key = "rec:" + rec.id) {
                    AgainRow(
                        title = stringResource(Res.string.mgp_your_recording),
                        subtitle = listOfNotNull(
                            stringResource(Res.string.mgp_recorded_on, SportsDates.weekdayLabel(rec.startedAtMs)),
                            rec.durationSec.takeIf { it > 0 }?.let { hoursMinutes(it.toLong()) },
                        ).joinToString(" · "),
                        tag = stringResource(Res.string.mgp_tag_recorded), full = false, sides = sides,
                        onPlay = { actions.onPlayRecording(rec) },
                    )
                }
            }
            val looking = vodLooked == null || official == null
            if (againCount == 0) {
                item(key = "replays-none") {
                    Text(
                        when {
                            looking -> stringResource(Res.string.iptv_sports_looking_for_replays)
                            vodAddons != null && vodAddons.isEmpty() ->
                                stringResource(Res.string.iptv_sports_replays_from_addons)
                            else -> (vodAddons?.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.iptv_sports_no_replay_in_addons, it.joinToString(", ")) }
                                ?: stringResource(Res.string.iptv_sports_no_replay_in_sports_addons)) +
                                " " + stringResource(Res.string.iptv_sports_replays_added_later)
                        },
                        style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted,
                    )
                }
            }
            // Only for people who don't have Nuvio Live Sports, when it has nothing else to watch again: a button
            // straight to Add-ons (the TV's card).
            if (suggestNuvioSports && !looking && replays.isEmpty()) {
                item(key = "nuvio-sports") {
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(tokens.shapes.card).background(tokens.colors.surface)
                            .padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s12),
                        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s10),
                    ) {
                        Text(stringResource(Res.string.mgp_no_replays), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textSecondary)
                        DialogButton(text = stringResource(Res.string.mgp_get_nuvio_sports), style = DialogButtonStyle.Primary, onClick = actions.onOpenAddons)
                    }
                }
            }
            // Your channels, folded into one line (open it for Watch from start).
            if (suggestedRows.isNotEmpty()) {
                item(key = "channels-fold") {
                    val fromStart = suggestedRows.count { it.hasCatchup }
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(tokens.shapes.card).background(tokens.colors.surface)
                            .clickable(onClickLabel = if (channelsOpen) stringResource(Res.string.action_close) else stringResource(Res.string.iptv_sports_open)) { channelsOpen = !channelsOpen }
                            .padding(horizontal = NuvioTokens.Space.s12, vertical = NuvioTokens.Space.s8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
                    ) {
                        Icon(Icons.Filled.LiveTv, contentDescription = null, tint = tokens.colors.textMuted, modifier = Modifier.size(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pluralStringResource(Res.plurals.iptv_sports_shown_on_channels, suggestedRows.size, suggestedRows.size), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (fromStart > 0) stringResource(Res.string.iptv_sports_catchup_from_start, fromStart) else stringResource(Res.string.iptv_sports_hold_channel_for_more),
                                style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted,
                            )
                        }
                        Icon(Icons.Filled.ExpandMore, contentDescription = null, tint = tokens.colors.textMuted, modifier = Modifier.rotate(if (channelsOpen) 180f else 0f))
                    }
                }
            }
        } else {
            // ---- live or coming up: your channels, each with what its guide says
            item(key = "channels-h") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
                    SectionHeading(stringResource(Res.string.livetv_sports_watch_on).uppercase(), null, modifier = Modifier.weight(1f))
                    if (matching) NuvioLoadingIndicator(size = NuvioTokens.Space.s16)
                    if (gameMatches.isNotEmpty()) {
                        GameSourceOrderButton(liveSettings, playlistNames, gameAddons, LiveTvPreferences::updateSettings)
                        if (canRecheckGame && candidates.isNotEmpty()) {
                            Chip(
                                label = stringResource(Res.string.sports_checks_recheck),
                                selected = false,
                                enabled = !handingOff && mayRecheck,
                                onClick = {
                                    if (onVisibleGame() && SportsChannelChecks.recheck(ev.id, checkProfileId)) {
                                        SportsChannelChecks.prioritize(ev.id, visibleChannelKeys())
                                    }
                                },
                            )
                        }
                    }
                }
            }
            if (suggestedRows.isEmpty()) {
                item(key = "channels-none") {
                    Text(
                        if (!hasChannels) stringResource(Res.string.iptv_sports_add_playlist_hint) else if (matching) stringResource(Res.string.iptv_sports_looking_through_channels) else stringResource(Res.string.livetv_sports_no_channels),
                        style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted,
                    )
                }
            }
        }
        if (ev.state != GameState.POST || channelsOpen) {
            if (checkEnabled && suggestedRows.isNotEmpty()) {
                item(key = "channels-checked") { ChannelCheckSummary(suggestedRows.map { probeResults[it.match.channel.key] }, now) }
            }
            items(suggestedRows, key = { "c:" + it.match.channel.key }) { row ->
                val m = row.match
                val guide = if (m.channel.sourceId == SportsAddonSource.SOURCE_ID || ev.state == GameState.POST) null else guideLine(ev, m, guideNow[m.channel.key], now, use24h)
                SportsChannelRow(
                    row = row, guide = guide, ev = ev,
                    probe = probeResults[m.channel.key],
                    best = m.channel.key == bestKey,
                    onPlay = { c -> actions.onPlay(c.channel, ev.title.takeUnless { ev.state == GameState.POST }) },
                    onLongPress = { c ->
                        if (c.channel.sourceId != SportsAddonSource.SOURCE_ID || mayPreview(c.channel)) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress); channelMenu = c
                        }
                    },
                )
            }
        }
        // ---- tabs: Overview (scoring, periods, results) and the feed's extras
        if (tabs.isNotEmpty() && tab != null) {
            item(key = "tabs") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = NuvioTokens.Space.s8).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
                ) {
                    tabs.forEach { t ->
                        val selected = t.title == tab.title
                        Column(
                            modifier = Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(NuvioTokens.Radius.sm)).clickable { tabName = t.title }
                                .padding(horizontal = NuvioTokens.Space.s10),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(t.title, style = MaterialTheme.typography.titleSmall, color = if (selected) tokens.colors.textPrimary else tokens.colors.textMuted, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                            Spacer(Modifier.height(NuvioTokens.Space.s6))
                            Box(Modifier.width(28.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) tokens.colors.accent else Color.Transparent))
                        }
                    }
                }
            }
            if (tab === timeline) mobileMatchTimelineItems(incidents)
            else item(key = "tab:" + tab.title) { tab.content() }
        }
    }

    if (askRecord) {
        // Resolved here, in composable scope: the record callback itself is not composable, and the description is stored.
        val subtitle = ev.displaySubtitle()
        RecordDialog(ev, ownChannels, use24h, onRecord = { m, minutes -> askRecord = false; NuvioToastController.show(SportsRecordings.record(ev, m, minutes, subtitle = subtitle)) }, onDismiss = { askRecord = false })
    }
    if (fixing) FixChannelDialog(ev, ownChannels, onDismiss = { fixing = false })
    if (regionPick) {
        RegionDialog(gameMatches.map { SportsMatcher.channelRegionCode(it.channel) }, settings.channelRegion, onPick = { repo.updateSettings { s -> s.copy(channelRegion = it) }; regionPick = false }, onDismiss = { regionPick = false })
    }
    channelMenu?.let { m ->
        ChannelMenuSheet(
            ev, m, actions, onDismiss = { channelMenu = null },
            onPreview = if (mayPreview(m.channel)) ({ previewKey = m.channel.key }) else null,
        )
    }
    teamSheet?.let { t -> TeamSheet(t, actions, onDismiss = { teamSheet = null }) }
}

@Composable
private fun SectionHeading(text: String, count: String?, modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    Row(modifier = modifier.padding(top = NuvioTokens.Space.s8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = tokens.colors.textSecondary, fontWeight = FontWeight.Bold)
        count?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = tokens.colors.textMuted) }
    }
}

/**
 * The scoreboard: the two teams either side in their colours (tap one for its card), the score or
 * the start time in the middle with the state under it, then when it is and the TV networks.
 */
@Composable
private fun Scoreboard(
    ev: SportsEvent,
    sides: List<Side>,
    follows: SportsFollows,
    tables: Map<String, Standings>,
    extras: GameExtras?,
    matches: List<ChannelMatch>,
    now: Long,
    use24h: Boolean,
    hide: Boolean,
    onTeam: (TeamInfo) -> Unit,
) {
    val league = SportsCatalog.league(ev.leagueId)
    val showScore = ev.hasScore && !hide
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(NuvioTokens.Radius.xl)).background(featuredBrush(sides, league))
            .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f)))
            .padding(horizontal = NuvioTokens.Space.s10, vertical = NuvioTokens.Space.s14),
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s10),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (sides.size == 2) {
            val table = tables[ev.leagueId]
            Row(verticalAlignment = Alignment.CenterVertically) {
                sides.forEachIndexed { i, s ->
                    if (i == 1) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = NuvioTokens.Space.s4)) {
                            if (showScore) {
                                Text("${sides[0].score ?: "–"} – ${sides[1].score ?: "–"}", style = MaterialTheme.typography.displaySmall, color = Color.White, fontWeight = FontWeight.Black, maxLines = 1)
                            } else {
                                Text(if (ev.state == GameState.PRE && ev.hasTime) startLabel(ev, use24h) else if (sport(ev).homeFirst) "v" else "at", style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Black, maxLines = 1)
                            }
                            Spacer(Modifier.height(NuvioTokens.Space.s4))
                            when (ev.state) {
                                GameState.LIVE -> SportsBadge(if (showScore) stringResource(Res.string.iptv_sports_live) + " " + cornerStatus(ev, use24h, hide) else stringResource(Res.string.iptv_sports_live), SportsLiveRed)
                                GameState.PRE -> SportsBadge(if (ev.hasTime) countdownLabel(ev.startMs, now) else ev.displayNote() ?: startLabel(ev, use24h), Color.Black.copy(alpha = 0.35f))
                                else -> SportsBadge(cornerStatus(ev, use24h, hide), Color.Black.copy(alpha = 0.35f))
                            }
                        }
                    }
                    val followed = follows.followsTeam(ev.leagueId, s.team.id)
                    val sub = when {
                        ev.state == GameState.PRE && !hide && sport(ev) == Sport.AMERICAN_FOOTBALL ->
                            listOfNotNull(s.record, preGameLine(s, table, extras)).joinToString(" · ")
                        ev.state == GameState.PRE && !hide -> preGameLine(s, table, extras)
                        !hide -> table?.placeParts(s.team.id)?.first?.let { listOfNotNull(it, s.record).joinToString(" · ") } ?: s.record
                        else -> null
                    }
                    Column(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(NuvioTokens.Radius.md)).clickable(onClickLabel = s.team.name) { onTeam(s.team) }.padding(vertical = NuvioTokens.Space.s4),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
                    ) {
                        TeamLogo(s.team, 56.dp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
                            Text(
                                s.rankedName + (if (followed) " ★" else ""),
                                style = MaterialTheme.typography.titleSmall, color = Color.White,
                                fontWeight = if (ev.state == GameState.POST && s.winner) FontWeight.Black else FontWeight.Bold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            OffenseMarker(s, sport(ev), !hide && ev.state == GameState.LIVE, size = 20.dp)
                        }
                        sub?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                    }
                }
            }
        } else {
            Text(eventHeadline(ev, league), style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            ev.about?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
            when (ev.state) {
                GameState.LIVE -> SportsBadge(stringResource(Res.string.iptv_sports_live), SportsLiveRed)
                else -> SportsBadge(cornerStatus(ev, use24h, hide), Color.Black.copy(alpha = 0.35f))
            }
        }
        if (ev.state == GameState.LIVE) NuvioProgressBar(progress = progressOf(ev, now), height = NuvioTokens.Space.s3, modifier = Modifier.padding(horizontal = NuvioTokens.Space.s8))
        val whenText = when (ev.state) {
            GameState.LIVE -> null
            GameState.PRE -> if (ev.hasTime) dayWord(ev.startMs, now) + " " + startLabel(ev, use24h) else ev.displayNote()
            GameState.POST -> dayWord(ev.startMs, now)
            GameState.OFF -> ev.displayStatus() ?: stringResource(Res.string.iptv_sports_postponed)
        }
        // The channel of yours the game is on first (before it starts), then the TV networks.
        val shownNetworks = (listOfNotNull(matches.firstOrNull()?.channel?.name?.takeIf { it.isNotBlank() && ev.state == GameState.PRE }) + ev.broadcasts).distinct().take(3)
        val line = listOfNotNull(whenText, ev.displaySubtitle()?.takeIf { sides.size == 2 }, shownNetworks.joinToString(", ").ifBlank { null }).joinToString(" · ")
        if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.9f), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        ev.situation?.takeIf { !hide }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.9f), textAlign = TextAlign.Center) }
    }
}

private fun sport(ev: SportsEvent): Sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER

/** The programme a channel's catch-up plays for [ev]: its guide listing when it starts with the game, else the game's own times. */
private fun catchupProgram(ev: SportsEvent, m: ChannelMatch): EpgProgram {
    val league = SportsCatalog.league(ev.leagueId)
    return m.program?.takeIf { it.startMs <= ev.startMs + 30 * 60_000L }
        ?: EpgProgram(startMs = ev.startMs, stopMs = ev.endMs ?: (ev.startMs + (league?.minutes ?: 180) * 60_000L), title = ev.title)
}

/** 7500 seconds -> "2:05". */
private fun hoursMinutes(seconds: Long): String = "${seconds / 3600}:${((seconds % 3600) / 60).toString().padStart(2, '0')}"

/** A Watch it again row that isn't an add-on video (catch-up, your recording): the replay row's look. */
@Composable
private fun AgainRow(title: String, subtitle: String, tag: String, full: Boolean, sides: List<Side>, onPlay: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth().clip(tokens.shapes.card).background(tokens.colors.surface).clickable(onClickLabel = stringResource(Res.string.action_play), onClick = onPlay)
            .padding(NuvioTokens.Space.s10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
    ) {
        Box(
            modifier = Modifier.width(88.dp).height(50.dp).clip(RoundedCornerShape(NuvioTokens.Radius.md)).background(featuredBrush(sides, null)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SportsBadge(tag, if (full) tokens.colors.accent.copy(alpha = 0.22f) else tokens.colors.surfaceElevated, if (full) tokens.colors.accent else tokens.colors.textSecondary)
        }
    }
}

/** A replay or highlight: a tile in the teams' colours, its name, where it's from and how long, and a tag. */
@Composable
private fun ReplayRow(m: ChannelMatch, sides: List<Side>, onPlay: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val kind = (m.how as? MatchReason.Video)?.kind
    val how = m.how.text()
    // The kind stays an internal code; only the displayed word comes from resources.
    val tag = when {
        kind == VideoKind.FULL_GAME || kind == VideoKind.REPLAY -> Res.string.iptv_sports_replay_full_game to true
        kind == VideoKind.CONDENSED || kind == VideoKind.CONDENSED_GAME -> Res.string.iptv_sports_replay_condensed to false
        m.channel.sourceId == SportsVideos.SOURCE_ID -> Res.string.iptv_sports_replay_official to false
        else -> null
    }
    Row(
        modifier = Modifier.fillMaxWidth().clip(tokens.shapes.card).background(tokens.colors.surface).clickable(onClickLabel = stringResource(Res.string.action_play), onClick = onPlay)
            .padding(NuvioTokens.Space.s10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
    ) {
        Box(
            modifier = Modifier.width(88.dp).height(50.dp).clip(RoundedCornerShape(NuvioTokens.Radius.md)).background(featuredBrush(sides, null)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2)) {
            Text(m.channel.name, style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(m.how.text(), m.quality).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            tag?.let { (text, full) ->
                SportsBadge(stringResource(text), if (full) tokens.colors.accent.copy(alpha = 0.22f) else tokens.colors.surfaceElevated, if (full) tokens.colors.accent else tokens.colors.textSecondary)
            }
        }
    }
}

/** Before a game: "3rd · WWDLW · 62% win" for one side, from the table and the game's extras. */
@Composable
private fun preGameLine(s: Side, table: Standings?, x: GameExtras?): String? {
    val row = table?.find(s.team.id)?.second
    val form = x?.form?.firstOrNull { it.teamId == s.team.id || it.team.equals(s.team.name, true) }?.results?.joinToString("") { it.take(1) } ?: row?.form
    val win = if (s.home) x?.homeWin else x?.awayWin
    return listOfNotNull(row?.pos?.let { Standings.ordinal(it) }, form?.takeLast(5)?.uppercase()?.takeIf { it.isNotEmpty() }, win?.let { stringResource(Res.string.iptv_sports_win_chance_short, it.roundToInt()) })
        .joinToString(" · ").ifBlank { null }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SportsChannelRow(row: SportsChannelRowInfo, guide: GuideLine? = null, onPlay: (ChannelMatch) -> Unit, onLongPress: (ChannelMatch) -> Unit, ev: SportsEvent? = null, probe: SportsProbeResult? = null, best: Boolean = false) {
    val tokens = MaterialTheme.nuvio
    val m = row.match
    // The name without provider tags and quality words: the quality shows as badges instead.
    val (tags, name) = remember(m.channel.name) { ChannelNameTags.split(m.channel.name) }
    val broken = probe?.status == SportsProbeStatus.UNAVAILABLE
    Row(
        modifier = Modifier.fillMaxWidth().clip(tokens.shapes.card).background(tokens.colors.surface)
            .combinedClickable(onClick = { onPlay(m) }, onLongClick = { onLongPress(m) })
            .heightIn(min = 60.dp)
            .alpha(if (broken) 0.6f else 1f)
            .padding(horizontal = NuvioTokens.Space.s12, vertical = NuvioTokens.Space.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
    ) {
        ChannelLogo(m.channel, size = 40.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, color = tokens.colors.textPrimary, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (best) SportsBadge(stringResource(Res.string.sports_channel_best), tokens.colors.accent, tokens.colors.onAccent)
                if (row.copies > 1) Text("+${row.copies - 1}", style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted)
            }
            // A stream check that found a problem says so first; otherwise what the channel's guide
            // says (green: showing it now; amber: something else on).
            val problem = when (probe?.status) {
                SportsProbeStatus.UNAVAILABLE -> Res.string.sports_channel_check_unavailable
                SportsProbeStatus.UNVERIFIED -> Res.string.sports_channel_check_unverified
                SportsProbeStatus.PROTECTED -> Res.string.sports_channel_check_protected
                else -> null
            }
            if (problem != null) {
                val c = if (broken) Color(0xFFFF9B95) else Color(0xFFF0C36A)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(c))
                    Text(stringResource(problem), style = MaterialTheme.typography.labelMedium, color = c, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            } else if (guide != null) {
                val c = guideColor(guide.kind)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(c))
                    Text(guide.text, style = MaterialTheme.typography.labelMedium, color = c, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(
                text = listOfNotNull(
                    tags.joinToString(" ").takeIf { it.isNotEmpty() },
                    m.channel.sourceName.takeIf { it.isNotBlank() },
                    guide?.takeIf { it.kind != GuideKind.NOW }?.detail
                        ?: m.program?.let { p -> "${sportsClock(p.startMs)} ${localizedGuideTitle(p.title)}" } ?: m.how.text(),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (probe?.status == SportsProbeStatus.CHECKING) {
                Text(stringResource(Res.string.sports_channel_check_checking), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textSecondary)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
            row.quality?.let { quality ->
                val tier = quality.tier
                val rate = quality.rateBadge
                if (tier != null || rate != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
                        tier?.let { QualityBadge(it, solid = quality.measured, top = it == "4K") }
                        rate?.let { QualityBadge(it, solid = quality.measured, top = false) }
                    }
                } else {
                    SportsBadge(quality.label, tokens.colors.surfaceElevated, tokens.colors.textSecondary)
                }
            }
            when {
                row.usedBackup -> SportsBadge(stringResource(Res.string.livetv_sports_used_backup), tokens.colors.surfaceElevated, tokens.colors.textSecondary)
                m.score >= 150 -> SportsBadge(stringResource(Res.string.livetv_sports_your_pick), tokens.colors.accent, tokens.colors.onAccent)
                // The guide line says it already; only "maybe" stays next to it.
                m.sure && guide == null && ev?.state != GameState.POST -> SportsBadge(stringResource(Res.string.livetv_sports_showing_it), Color(0xFF2E9E5B))
                !m.sure -> SportsBadge(stringResource(Res.string.livetv_sports_maybe), tokens.colors.surfaceElevated, tokens.colors.textSecondary)
            }
        }
        Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(Res.string.action_play), tint = tokens.colors.textPrimary)
    }
}

/**
 * A quality badge (4K, FHD, HD, SD, 50fps): filled when the stream itself was checked, outlined
 * when it's only what the name or an earlier guess says. [top] (4K) uses the accent colour.
 */
@Composable
private fun QualityBadge(text: String, solid: Boolean, top: Boolean) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(NuvioTokens.Radius.xs)
    val fill = when {
        !solid -> Color.Transparent
        top -> tokens.colors.accent
        text == "FHD" -> tokens.colors.textPrimary.copy(alpha = 0.9f)
        text == "SD" -> Color.Transparent
        else -> tokens.colors.surfaceElevated
    }
    val color = when {
        solid && top -> tokens.colors.onAccent
        solid && text == "FHD" -> tokens.colors.background
        top -> tokens.colors.accent
        else -> tokens.colors.textSecondary
    }
    Text(
        text = text, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Black, maxLines = 1,
        modifier = Modifier.clip(shape).background(fill)
            .border(1.dp, if (solid && text != "SD") Color.Transparent else color.copy(alpha = 0.6f), shape)
            .padding(horizontal = NuvioTokens.Space.s6, vertical = NuvioTokens.Space.s2),
    )
}

/** "All 8 working · checked 2 min ago" (green) or "7 of 8 working…" (amber) above the channels. */
@Composable
private fun ChannelCheckSummary(results: List<SportsProbeResult?>, now: Long) {
    val c = sportsCheckCounts(results) ?: return
    val count = when {
        c.busy && c.working + c.broken == 0 -> null
        c.working == c.total -> if (c.total == 1) stringResource(Res.string.sports_channel_check_available) else stringResource(Res.string.sports_checks_all_working, c.total)
        c.working + c.broken == 0 -> null
        c.broken == 0 -> stringResource(Res.string.sports_checks_some_working, c.working)
        else -> stringResource(Res.string.sports_checks_of_working, c.working, c.working + c.broken)
    }
    if (c.busy && count == null) {
        Text(stringResource(Res.string.sports_checks_checking), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.nuvio.colors.textMuted)
        return
    }
    val unchecked = if (!c.busy && c.notChecked > 0) stringResource(Res.string.sports_checks_not_checked, c.notChecked) else null
    if (count == null && unchecked == null) return
    val seconds = if (c.newestMs > 0) (now - c.newestMs).coerceAtLeast(0) / 1_000 else -1
    val age = when {
        c.busy -> stringResource(Res.string.sports_checks_checking)
        seconds < 0 -> null
        seconds < 60 -> stringResource(Res.string.sports_checks_just_now)
        seconds < 3_600 -> stringResource(Res.string.sports_checks_minutes_ago, (seconds / 60).toInt())
        else -> stringResource(Res.string.sports_checks_hours_ago, (seconds / 3_600).toInt())
    }
    Text(
        listOfNotNull(count, unchecked, age).joinToString(" · "),
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        color = if (c.broken == 0) Color(0xFF5FD38D) else Color(0xFFF0C36A),
    )
}

@Composable
private fun PlayRow(p: ScoringPlay) {
    val tokens = MaterialTheme.nuvio
    // The word behind an empty text ("Goal"/"Score" in the feed), then the assist after it (the feed used to put "(assist: …)" before the detail; same information, after the text now), then "(unassisted)" for a HockeyTech goal with no assists.
    val text = when (p.textCode) {
        "goal" -> stringResource(Res.string.livetv_sports_moment_goal)
        "score" -> stringResource(Res.string.livetv_sports_play_score)
        else -> p.text
    } + (p.assist?.let { " " + stringResource(Res.string.livetv_sports_moment_assist, it) } ?: "") +
        (if (p.unassisted) " " + stringResource(Res.string.livetv_sports_moment_unassisted) else "")
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = NuvioTokens.Space.s2), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
        Text(p.clock, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, modifier = Modifier.width(64.dp))
        p.teamAbbr?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textSecondary, fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp)) }
        Text(text, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textPrimary, modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (p.awayScore != null && p.homeScore != null) Text("${p.awayScore}–${p.homeScore}", style = MaterialTheme.typography.labelMedium, color = tokens.colors.textSecondary, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PeriodTable(sides: List<Side>, sport: Sport) {
    val tokens = MaterialTheme.nuvio
    val n = sides.maxOf { it.periods.size }
    val heading = when (sport) { Sport.BASEBALL -> stringResource(Res.string.iptv_sports_period_innings); Sport.HOCKEY -> stringResource(Res.string.iptv_sports_period_periods); Sport.FOOTBALL, Sport.RUGBY, Sport.HANDBALL -> stringResource(Res.string.iptv_sports_period_halves); else -> stringResource(Res.string.iptv_sports_period_quarters) }
    Column(modifier = Modifier.fillMaxWidth().clip(tokens.shapes.card).background(tokens.colors.surface).padding(NuvioTokens.Space.s10), verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
        Row {
            Text(heading, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, modifier = Modifier.weight(1f))
            (1..n).forEach { Text(it.toString(), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, modifier = Modifier.width(28.dp), textAlign = TextAlign.Center) }
            Text(stringResource(Res.string.iptv_sports_period_total), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, modifier = Modifier.width(32.dp), textAlign = TextAlign.Center)
        }
        sides.forEach { s ->
            Row {
                Text(s.team.abbr.ifBlank { s.team.name }, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                (0 until n).forEach { i -> Text(s.periods.getOrNull(i) ?: "-", style = MaterialTheme.typography.bodySmall, color = tokens.colors.textSecondary, modifier = Modifier.width(28.dp), textAlign = TextAlign.Center) }
                Text(s.score ?: "-", style = MaterialTheme.typography.bodySmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.Black, modifier = Modifier.width(32.dp), textAlign = TextAlign.Center)
            }
        }
    }
}

/** A game's scoring plays, kept up to date while it's on. */
@Composable
private fun rememberScoringPlays(ev: SportsEvent, hideScores: Boolean): List<ScoringPlay> {
    var plays by remember(ev.id) { mutableStateOf<List<ScoringPlay>>(emptyList()) }
    val latest = rememberUpdatedState(ev)
    LaunchedEffect(ev.id, ev.state, ev.away?.score, ev.home?.score, hideScores) {
        if (hideScores) return@LaunchedEffect
        while (true) {
            val e = latest.value
            if (e.state != GameState.PRE) plays = runCatching { SportsRepository.scoringPlays(e) }.getOrDefault(emptyList())
            if (e.state != GameState.LIVE) break
            delay(30_000)
        }
    }
    return plays
}

/** The game's extras, asked again every minute while it's on (once otherwise). */
@Composable
private fun rememberGameExtras(ev: SportsEvent, scoreDelaySeconds: Int): GameExtras? {
    var extras by remember(ev.id, scoreDelaySeconds) { mutableStateOf<GameExtras?>(null) }
    val latest = rememberUpdatedState(ev)
    LaunchedEffect(ev.id, ev.state, scoreDelaySeconds) {
        while (true) {
            runCatching { SportsRepository.gameExtras(latest.value) }.getOrNull()?.let { extras = it }
            if (latest.value.state != GameState.LIVE) break
            delay(60_000)
        }
    }
    return extras
}

// ------------------------------------------------------------------ dialogs and sheets

@Composable
private fun RecordDialog(ev: SportsEvent, matches: List<ChannelMatch>, use24h: Boolean, onRecord: (ChannelMatch, Int) -> Unit, onDismiss: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val channels = remember(matches) { matches.take(6) }
    var pick by remember(ev.id) { mutableIntStateOf(0) }
    var minutes by remember(ev.id) { mutableIntStateOf(SportsRecordings.defaultLength(ev)) }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.livetv_sports_record), message = ev.title) {
        if (channels.isEmpty()) Text(stringResource(Res.string.iptv_sports_no_channel_for_game), style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted)
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
            channels.forEachIndexed { i, m ->
                DialogOption(text = m.channel.name, description = listOfNotNull(m.channel.sourceName.takeIf { it.isNotBlank() }, if (m.sure) stringResource(Res.string.iptv_sports_showing_it_label) else stringResource(Res.string.iptv_sports_maybe_label)).joinToString(" · "), selected = i == pick, onClick = { pick = i })
            }
        }
        Text(stringResource(Res.string.iptv_sports_record_for), style = MaterialTheme.typography.labelMedium, color = tokens.colors.textMuted)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
            SportsRecordings.LENGTHS.forEach { len -> Chip(label = SportsRecordings.label(len), selected = len == minutes, onClick = { minutes = len }) }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(text = stringResource(Res.string.livetv_sports_record), style = DialogButtonStyle.Primary, enabled = channels.isNotEmpty(), onClick = { channels.getOrNull(pick)?.let { onRecord(it, minutes) } })
        }
    }
}

@Composable
internal fun FixChannelDialog(
    ev: SportsEvent,
    matches: List<ChannelMatch>,
    onDismiss: () -> Unit,
    findChannels: suspend (SportsEvent) -> Int = { SportsRepository.findChannelsForGame(it) },
) {
    var picking by remember(ev.id) { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<LiveChannel?>(null) }
    val pick = chosen
    if (pick != null) {
        val networks = ev.broadcasts
        val league = SportsCatalog.league(ev.leagueId)
        val teams = ev.ordered(league?.sport ?: Sport.OTHER).map { it.team }
        val savedThisGame = stringResource(Res.string.iptv_sports_saved_game_on_channel, ev.title, pick.name)
        if (networks.isEmpty() && teams.isEmpty() && league?.kind != LeagueKind.EVENT) {
            LaunchedEffect(pick.key) {
                SportsRepository.pickChannel(ev, pick.key, forNetworks = false)
                NuvioToastController.show(savedThisGame)
                onDismiss()
            }
            return
        }
        DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.iptv_sports_use_channel_for_more, pick.name), message = stringResource(Res.string.iptv_sports_pick_network_or_team, pick.name)) {
            Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
                networks.firstOrNull()?.let { n ->
                    val savedNetwork = stringResource(Res.string.iptv_sports_saved_games_use_channel, n, pick.name)
                    DialogOption(text = stringResource(Res.string.iptv_sports_yes_every_game, n), selected = false, onClick = { SportsRepository.pickChannel(ev, pick.key, forNetworks = true); NuvioToastController.show(savedNetwork); onDismiss() })
                }
                if (league?.kind == LeagueKind.EVENT) {
                    val savedLeague = stringResource(Res.string.iptv_sports_saved_league_events, league.name, pick.name)
                    DialogOption(text = stringResource(Res.string.iptv_sports_yes_every_league_event, league.name), selected = false, onClick = { SportsRepository.pickChannel(ev, pick.key, forNetworks = false, forLeague = true); NuvioToastController.show(savedLeague); onDismiss() })
                }
                teams.forEach { t ->
                    val savedTeam = stringResource(Res.string.iptv_sports_saved_games_use_channel, t.name, pick.name)
                    DialogOption(text = stringResource(Res.string.iptv_sports_yes_every_game, t.name), selected = false, onClick = { SportsRepository.pickChannel(ev, pick.key, forNetworks = false, forTeam = t); NuvioToastController.show(savedTeam); onDismiss() })
                }
                DialogOption(text = stringResource(Res.string.iptv_sports_just_this_game), selected = false, onClick = { SportsRepository.pickChannel(ev, pick.key, forNetworks = false); NuvioToastController.show(savedThisGame); onDismiss() })
            }
            DialogButtons { DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss) }
        }
        return
    }
    if (picking) {
        ChannelPickerDialog(title = stringResource(Res.string.iptv_sports_pick_channel_for_game, ev.title), onPick = { chosen = it }, onDismiss = onDismiss)
        return
    }
    var searching by remember(ev.id) { mutableStateOf(false) }
    var message by remember(ev.id) { mutableStateOf(Res.string.livetv_sports_find_channels_help) }
    val updated = stringResource(Res.string.livetv_sports_find_channels_updated, ev.title)
    LaunchedEffect(ev.id, searching) {
        if (searching) {
            try {
                if (findChannels(ev) > 0) {
                    NuvioToastController.show(updated)
                    onDismiss()
                } else {
                    message = Res.string.livetv_sports_find_channels_none
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = Res.string.livetv_sports_find_channels_error
            } finally {
                searching = false
            }
        }
    }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.livetv_sports_fix_channel), message = stringResource(message)) {
        DialogOption(
            text = stringResource(if (searching) Res.string.livetv_sports_finding_channels else Res.string.livetv_sports_find_channels),
            selected = false,
            enabled = !searching,
            role = androidx.compose.ui.semantics.Role.Button,
            onClick = { message = Res.string.livetv_sports_find_channels_help; searching = true },
        )
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
            items(matches, key = { it.channel.key }) { m ->
                val notUsedToast = stringResource(Res.string.iptv_sports_channel_not_used, m.channel.name)
                DialogOption(text = m.channel.name, description = stringResource(Res.string.livetv_sports_not_this_channel), selected = false, onClick = {
                    SportsRepository.blockChannel(ev, m.channel.key)
                    NuvioToastController.show(notUsedToast)
                })
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(text = stringResource(Res.string.livetv_sports_pick_channel), style = DialogButtonStyle.Primary, onClick = { picking = true })
        }
    }
}

/** Any channel, by name. */
@Composable
internal fun ChannelPickerDialog(title: String, onPick: (LiveChannel) -> Unit, onDismiss: () -> Unit, channels: List<LiveChannel>? = null) {
    var query by remember { mutableStateOf("") }
    val all = channels ?: remember { SportsRepository.channelsForPicker() }
    var result by remember(all) { mutableStateOf<ChannelPickerSearchResult<LiveChannel>?>(null) }
    LaunchedEffect(all) {
        channelPickerSearchResults(all, snapshotFlow { query }) { it.name }.collect { result = it }
    }
    val shown = result?.forQuery(query).orEmpty()
    DialogSurface(onDismissRequest = onDismiss, title = title) {
        NuvioInputField(value = query, onValueChange = { query = it }, placeholder = stringResource(Res.string.iptv_sports_channel_name))
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
            items(shown, key = { it.key }) { ch ->
                DialogOption(text = ch.name, description = ch.group + " · " + ch.sourceName, selected = false, onClick = { onPick(ch) })
            }
        }
        DialogButtons { DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss) }
    }
}

@Composable
private fun RegionDialog(codes: Collection<String?>, current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val choices = remember(codes, current) { ChannelRegions.choicesFor(codes, current) }
    DialogSurface(onDismissRequest = onDismiss, title = stringResource(Res.string.livetv_sports_channels_from), message = stringResource(Res.string.iptv_sports_region_hint)) {
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4)) {
            DialogOption(text = stringResource(Res.string.iptv_sports_region_all), description = pluralStringResource(Res.plurals.iptv_sports_region_channels_count, codes.size, codes.size), selected = current.isBlank(), onClick = { onPick("") })
            choices.forEach { (code, n) ->
                DialogOption(text = stringResource(ChannelRegions.name(code)), description = if (n == 0) stringResource(Res.string.iptv_sports_none_for_game) else pluralStringResource(Res.plurals.iptv_sports_region_channels_count, n, n), selected = code == current, onClick = { onPick(code) })
            }
        }
        DialogButtons { DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss) }
    }
}

/** Long-press on a channel: play, from the start, not this channel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelMenuSheet(ev: SportsEvent, m: ChannelMatch, actions: SportsActions, onDismiss: () -> Unit, onPreview: (() -> Unit)? = null) {
    val tokens = MaterialTheme.nuvio
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12)) {
            ChannelLogo(m.channel, size = 40.dp)
            Column {
                Text(m.channel.name, style = MaterialTheme.typography.titleMedium, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold)
                Text(m.how.text(), style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted)
            }
        }
        NuvioBottomSheetActionRow(title = if (ev.state == GameState.POST) stringResource(Res.string.livetv_sports_watch_live_channel) else stringResource(Res.string.action_play), icon = Icons.Filled.PlayArrow, onClick = {
            onDismiss(); actions.onPlay(m.channel, ev.title.takeUnless { ev.state == GameState.POST })
        })
        if (onPreview != null) {
            NuvioBottomSheetActionRow(title = stringResource(Res.string.sports_channel_preview_action), icon = Icons.Filled.LiveTv, onClick = {
                onDismiss()
                onPreview()
            })
        }
        if (m.catchup) {
            NuvioBottomSheetActionRow(title = stringResource(Res.string.livetv_watch_from_start), icon = Icons.Filled.Replay, onClick = {
                onDismiss()
                val league = SportsCatalog.league(ev.leagueId)
                val program = m.program?.takeIf { it.startMs <= ev.startMs + 30 * 60_000L }
                    ?: EpgProgram(startMs = ev.startMs, stopMs = ev.endMs ?: (ev.startMs + (league?.minutes ?: 180) * 60_000L), title = ev.title)
                actions.onPlayCatchup(m.channel, program)
            })
        }
        if (m.channel.sourceId != SportsAddonSource.SOURCE_ID) {
            val savedThisChannel = stringResource(Res.string.iptv_sports_saved_game_on_channel, ev.title, m.channel.name)
            val notUsedToast = stringResource(Res.string.iptv_sports_channel_not_used, m.channel.name)
            NuvioBottomSheetActionRow(title = stringResource(Res.string.iptv_sports_right_channel), icon = Icons.Filled.NotificationsActive, onClick = {
                onDismiss(); SportsRepository.pickChannel(ev, m.channel.key, forNetworks = false); NuvioToastController.show(savedThisChannel)
            })
            NuvioBottomSheetActionRow(title = stringResource(Res.string.livetv_sports_not_this_channel), icon = Icons.Filled.FiberManualRecord, onClick = {
                onDismiss(); SportsRepository.blockChannel(ev, m.channel.key); NuvioToastController.show(notUsedToast)
            })
        }
        Spacer(Modifier.height(NuvioTokens.Space.s12))
    }
}

/** A team's card: follow, and its games (results and what's next). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TeamSheet(team: TeamInfo, actions: SportsActions, onDismiss: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val repo = SportsRepository
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val follows by repo.follows.collectAsStateWithLifecycle()
    val settings by repo.settings.collectAsStateWithLifecycle()
    val use24h = use24h()
    val now = LiveTvClock.nowMs()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    var showPlayers by remember(team, profile) { mutableStateOf(false) }
    var selectedPlayer by remember(team, profile) { mutableStateOf<SportsPlayer?>(null) }
    var games by remember(team, profile) { mutableStateOf<List<SportsEvent>?>(null) }
    val gamesListState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(team, profile) {
        val loaded = try { repo.teamGames(team) } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { emptyList() }
        if (profile == LiveTvPreferences.activeProfile.value) {
            games = loaded
            val next = loaded.indexOfFirst { it.state != GameState.POST }.let { if (it < 0) (loaded.size - 3).coerceAtLeast(0) else (it - 1).coerceAtLeast(0) }
            gamesListState.scrollToItem(next)
        }
    }
    fun back() { when { selectedPlayer != null -> selectedPlayer = null; showPlayers -> showPlayers = false; else -> onDismiss() } }
    val followed = follows.followedTeam(team) != null
    NuvioModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, fullHeight = true) {
        // Handle nested Back before the dialog hides. Scrim/swipe/native dismissal has
        // already removed the presentation, so its callback must release the whole owner.
        com.nuvio.app.core.ui.PlatformBackHandler(enabled = showPlayers, onBack = ::back)
        if (showPlayers) {
            SportsTeamPlayers(team, selectedPlayer, onPick = { selectedPlayer = it }, onBack = ::back)
            return@NuvioModalBottomSheet
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s8)
                .clip(tokens.shapes.compactCard)
                .background(teamBandBrush(team))
                .padding(horizontal = NuvioTokens.Space.s12, vertical = NuvioTokens.Space.s10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        ) {
            TeamLogo(team, 44.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(team.fullName, style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(SportsCatalog.league(team.leagueId)?.name, team.record).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
            }
            Chip(label = if (followed) stringResource(Res.string.livetv_sports_following) else stringResource(Res.string.livetv_sports_follow), selected = followed, onClick = { repo.toggleTeam(team) })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s8)) {
            Chip(label = stringResource(Res.string.sports_roster_players), selected = false, onClick = { showPlayers = true })
        }
        val list = games
        if (list == null) {
            NuvioLoadingIndicator(modifier = Modifier.padding(NuvioTokens.Space.s24).align(Alignment.CenterHorizontally))
        } else {
            LazyColumn(
                state = gamesListState,
                modifier = Modifier.fillMaxWidth().heightIn(max = 600.dp),
                contentPadding = PaddingValues(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s8),
                verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
            ) {
                if (list.isEmpty()) item { Text(stringResource(Res.string.iptv_sports_no_games_known), style = MaterialTheme.typography.bodyMedium, color = tokens.colors.textMuted) }
                items(list, key = { it.id }) { ev ->
                    GameCard(ev, follows, now, use24h, settings.hideScores, channels = null) { onDismiss(); SportsAutoplay.selectGame(ev, actions) }
                }
            }
        }
    }
}

/**
 * Whether each side's scores by period add up to its score. ESPN's live rugby leaves them at 0
 * all game, which showed 0-0 halves beside a 32-12 score: for rugby such a table is left out.
 */
private fun periodsAddUp(sides: List<Side>): Boolean = sides.all { s ->
    val total = s.score?.toDoubleOrNull() ?: return@all true
    val parts = s.periods.map { it.toDoubleOrNull() ?: return@all true }
    parts.isEmpty() || kotlin.math.abs(parts.sum() - total) < 0.01
}
