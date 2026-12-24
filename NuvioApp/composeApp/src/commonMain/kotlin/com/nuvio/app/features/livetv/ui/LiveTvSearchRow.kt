package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.livetv.ondemand.vodHidden
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.features.livetv.LiveTvDeepLinks
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.model.LiveUserState
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.ondemand.OnDemandRepository
import com.nuvio.app.features.livetv.ondemand.VodItem
import com.nuvio.app.features.livetv.ondemand.VodKind
import com.nuvio.app.features.livetv.parental.ParentalControls
import com.nuvio.app.features.livetv.stalker.StalkerGateway
import androidx.compose.runtime.produceState
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_search_row_title
import nuvio.composeapp.generated.resources.livetv_search_ondemand_movies
import nuvio.composeapp.generated.resources.livetv_search_ondemand_series
import nuvio.composeapp.generated.resources.livetv_sports_live_now
import nuvio.composeapp.generated.resources.livetv_sports_upcoming
import org.jetbrains.compose.resources.stringResource

/** One Live TV search result: a channel, plus the show that matched (or is on now). */
internal data class LiveSearchHit(
    val channel: LiveChannel,
    val program: EpgProgram?,
    val live: Boolean,
)

private const val MAX_HITS = 200
private const val AHEAD_MS = 6L * 60 * 60 * 1000

/** Channels whose name/number match first, then channels with a matching show in the next 6 hours. */
internal fun liveTvSearchHits(
    visible: List<LiveChannel>,
    programs: Map<String, List<EpgProgram>>,
    query: String,
    now: Long,
): List<LiveSearchHit> {
    val q = query.trim()
    if (q.length < 2) return emptyList()
    fun current(c: LiveChannel): EpgProgram? =
        guideFor(c, programs).firstOrNull { it.startMs <= now && it.stopMs > now }

    val out = ArrayList<LiveSearchHit>()
    val seen = HashSet<String>()
    for (c in LiveTvViewState.search(visible, q)) {
        if (!seen.add(c.key)) continue
        val p = current(c)
        out += LiveSearchHit(c, p, p != null)
        if (out.size >= MAX_HITS) return out
    }
    for (c in visible) {
        if (c.key in seen) continue
        val p = guideFor(c, programs).firstOrNull {
            it.stopMs > now && it.startMs < now + AHEAD_MS && it.title.contains(q, ignoreCase = true)
        } ?: continue
        seen += c.key
        out += LiveSearchHit(c, p, p.startMs <= now)
        if (out.size >= MAX_HITS) break
    }
    return out
}

private fun guideFor(c: LiveChannel, programs: Map<String, List<EpgProgram>>): List<EpgProgram> =
    programs[c.key] ?: c.tvgId?.let { programs[it] } ?: emptyList()

/** The "Live TV" row shown above the catalog rows in Search. Nothing shows when there are no matches. */
@Composable
internal fun LiveTvSearchRow(
    query: String,
    modifier: Modifier = Modifier,
) {
    val list by LiveTvViewState.list.collectAsStateWithLifecycle()
    val programs by LiveTvRepository.programs.collectAsStateWithLifecycle()
    val revision by LiveTvRepository.guideGeneration.collectAsStateWithLifecycle()
    var hits by remember { mutableStateOf(emptyList<LiveSearchHit>()) }

    LaunchedEffect(query) {
        if (query.trim().length < 2) {
            hits = emptyList()
            return@LaunchedEffect
        }
        LiveTvRepository.ensureLoaded()
    }
    LaunchedEffect(query, list.visible, programs, revision) {
        if (query.trim().length < 2) return@LaunchedEffect
        delay(300)
        val now = LiveTvClock.nowMs()
        hits = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val visible = list.visible
            if (!com.nuvio.app.features.livetv.data.GuideDemand.compact || programs.isNotEmpty()) {
                return@withContext liveTvSearchHits(visible, programs, query, now)
            }
            // Preserve channel-first ranking and two-character searches. Never retain an entire
            // guide for a search. Stop paging as soon as the same result limit has been reached.
            val named = LiveTvViewState.search(visible, query.trim()).distinctBy { it.key }.take(MAX_HITS)
            val active = LiveTvRepository.displayedNowNext(named.map { it.key }, now)
            val out = named.map { LiveSearchHit(it, active[it.key]?.now, active[it.key]?.now != null) }.toMutableList()
            val seen = named.mapTo(HashSet()) { it.key }
            if (out.size < MAX_HITS) {
                for (batch in visible.asSequence().filterNot { it.key in seen }.chunked(96)) {
                    val guide = LiveTvRepository.programsIn(batch.map { it.key }, now, now + AHEAD_MS)
                    for (item in liveTvSearchHits(batch, guide, query, now)) {
                        if (seen.add(item.channel.key)) out += item
                        if (out.size == MAX_HITS) return@withContext out
                    }
                }
            }
            out
        }
    }
    if (hits.isEmpty() || query.trim().length < 2) return
    val layout = LiveTvPreferences.settings.collectAsStateWithLifecycle().value.searchResultsView

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.livetv_search_row_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (layout == "list") {
            androidx.compose.foundation.lazy.LazyColumn(
                Modifier.height(240.dp), contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                items(hits, key = { it.channel.key }) { hit ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(hit.channel.name) },
                        supportingContent = { Text(hit.program?.title?.let { localizedGuideTitle(it) }.orEmpty()) },
                        modifier = Modifier.clickable { LiveTvDeepLinks.handle(LiveTvDeepLinks.channelUrl(hit.channel.key)) }
                    )
                }
            }
        } else LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(hits, key = { it.channel.key }) { hit ->
                LiveSearchCard(hit, layout == "posters")
            }
        }
    }
}

@Composable
private fun LiveSearchCard(hit: LiveSearchHit, poster: Boolean) {
    val now = LiveTvClock.nowMs()
    val p = hit.program
    val image = p?.icon ?: hit.channel.logo
    Column(
        modifier = Modifier
            .width(if (poster) 130.dp else 200.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { LiveTvDeepLinks.handle(LiveTvDeepLinks.channelUrl(hit.channel.key)) },
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(if (poster) 188.dp else 112.dp).background(MaterialTheme.colorScheme.surface),
        ) {
            if (image != null) {
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    contentScale = if (p?.icon != null) ContentScale.Crop else ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(if (poster) 188.dp else 112.dp).padding(if (p?.icon != null) 0.dp else 16.dp),
                )
            }
            Text(
                text = stringResource(if (hit.live) Res.string.livetv_sports_live_now else Res.string.livetv_sports_upcoming),
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (hit.live) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (p != null && hit.live && p.stopMs > p.startMs) {
                val frac = ((now - p.startMs).toFloat() / (p.stopMs - p.startMs)).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)),
                )
                Box(
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(frac).height(3.dp)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        Column(modifier = Modifier.padding(8.dp)) {
            Text(
                text = p?.title?.let { localizedGuideTitle(it) } ?: hit.channel.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row {
                Text(
                    text = "${hit.channel.number} · ${hit.channel.name}" + if (hit.channel.sourceName.isNotBlank()) " · ${hit.channel.sourceName}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Lets the Search screen open an On Demand title; set by the main screen, which owns navigation. */
internal object OnDemandSearchBridge {
    var actions: OnDemandActions? = null
}

private data class ProviderSearchPolicy(
    val enabled: Boolean,
    val parentalPin: String,
    val lockAdult: Boolean,
    val merge: Boolean,
    val hiddenCategories: Set<String>,
    val hiddenPlaylists: Set<String>,
    val lockedGroups: Set<String>,
    val unlocked: Set<String>,
    val providers: List<PlaylistSource>,
)

private fun providerSearchPolicy(settings: LiveTvSettings, user: LiveUserState, providers: List<PlaylistSource>, unlocked: Set<String>) =
    ProviderSearchPolicy(settings.onDemandEnabled, settings.parentalPin, settings.lockAdultContent,
        settings.vodMergeDuplicates, user.vodHiddenCategories, user.hiddenPlaylists, user.lockedGroups, unlocked,
        providers.filter { it.enabled && it.importVod })

private class ProviderSearchOwner { var present = true }

private fun providerSearchItemCurrent(item: VodItem, providers: Map<String, PlaylistSource>): Boolean {
    val provider = providers[item.playlistId] ?: return false
    if (!provider.isStalker) return item.stalker == null
    val identity = item.stalker?.sourceIdentity?.takeIf { it.isNotBlank() } ?: return false
    return identity == runCatching { StalkerGateway.sourceIdentity(provider) }.getOrNull()
}

/** "On Demand: Movies" / "On Demand: Series" rows in Search: matches from your providers. */
@Composable
internal fun OnDemandSearchRows(
    query: String,
    modifier: Modifier = Modifier,
) {
    val q = query.trim()
    if (q.length < 2) return
    val actions = OnDemandSearchBridge.actions ?: return
    val version by OnDemandRepository.version.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val playlists by LiveTvPreferences.playlists.collectAsStateWithLifecycle()
    val user by LiveTvPreferences.userState.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val unlocked by ParentalControls.unlocked.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val active = LocalScreenActive.current
    val policy = providerSearchPolicy(settings, user, playlists, unlocked)
    // Retained callbacks belong to this request, including before a switch recomposes it.
    val requestProfile = profile
    val requestVersion = version
    val request = listOf(q, requestVersion, requestProfile, policy)
    val currentRequest by rememberUpdatedState(request)
    val currentActive by rememberUpdatedState(active)
    // A new profile/query/permission request owns fresh results and its own title sheet.
    key(request) {
        val owner = remember { ProviderSearchOwner() }
        DisposableEffect(owner) { onDispose { owner.present = false } }
        var selected by remember { mutableStateOf<VodItem?>(null) }
        fun admitted(): Boolean = owner.present && currentActive && currentRequest == request &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            requestProfile == LiveTvPreferences.activeProfile.value && requestProfile == ProfileRepository.activeProfileId &&
            requestVersion == OnDemandRepository.version.value && policy.enabled && policy == providerSearchPolicy(
                LiveTvPreferences.currentSettings(), LiveTvPreferences.currentUserState(), LiveTvPreferences.currentPlaylists(), ParentalControls.unlocked.value)
        val guardedActions = remember(actions, owner) {
            OnDemandActions(
                onPlay = { if (admitted()) actions.onPlay(it) },
                onOpenDetails = { type, id, title -> if (admitted()) actions.onOpenDetails(type, id, title) },
                onSeeAll = { kind, id, title -> if (admitted()) actions.onSeeAll(kind, id, title) },
                onOpenStreams = { if (admitted()) actions.onOpenStreams(it) },
                onOpenCatalog = { if (admitted()) actions.onOpenCatalog(it) },
            )
        }
        Column(modifier = modifier.fillMaxWidth()) {
            for (kind in listOf(VodKind.MOVIE, VodKind.SERIES)) {
                val items by produceState(emptyList<VodItem>(), kind, lifecycle, active) {
                    value = emptyList()
                    if (!active || !policy.enabled) return@produceState
                    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        value = emptyList()
                        try {
                            delay(300)
                            val cats = OnDemandRepository.categories(kind)
                            val providers = policy.providers.associateBy { it.id }
                            val excluded = user.vodHidden(cats) + cats.filter { c -> c.playlistId !in providers ||
                                ParentalControls.isLocked("vod:${c.uid}", c.name, settings, user.lockedGroups)
                            }.map { it.uid }
                            val found = OnDemandRepository.search(kind, q, excluded, limit = 40, merge = policy.merge)
                            currentCoroutineContext().ensureActive()
                            if (admitted()) value = found.filter { providerSearchItemCurrent(it, providers) && "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excluded }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { value = emptyList() }
                    }
                }
                if (active && lifecycleState.isAtLeast(Lifecycle.State.STARTED) && items.isNotEmpty()) {
                    Text(
                        text = stringResource(if (kind == VodKind.MOVIE) Res.string.livetv_search_ondemand_movies else Res.string.livetv_search_ondemand_series),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    if (settings.searchResultsView == "list") {
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.height(240.dp)) {
                            items(items, key = { it.uid }) { item ->
                                androidx.compose.material3.ListItem(
                                    headlineContent = { Text(item.displayTitle) },
                                    supportingContent = { Text(item.year?.toString().orEmpty()) },
                                    modifier = Modifier.clickable { if (admitted()) selected = item },
                                )
                            }
                        }
                    } else LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(bottom = 12.dp)) {
                        items(items, key = { it.uid }) { item ->
                            val match = rememberVodMatch(item)
                            NuvioPosterCard(title = match?.title ?: item.displayTitle,
                                imageUrl = match?.poster?.takeIf { it.isNotBlank() } ?: item.icon, fallbackImageUrl = item.icon,
                                detailLine = item.year?.toString(), isWatched = false, modifier = Modifier,
                                onClick = { if (admitted()) selected = item }, onLongClick = { if (admitted()) selected = item })
                        }
                    }
                }
            }
        }
        if (active && lifecycleState.isAtLeast(Lifecycle.State.STARTED)) {
            selected?.let { item -> OnDemandTitleSheet(item, guardedActions) { selected = null } }
        }
    }
}
