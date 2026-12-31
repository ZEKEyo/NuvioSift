package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.features.livetv.data.ChannelPlayChecks
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.model.ChannelGroup
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.sift.core.SiftTvServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.livetv_service_guide
import nuvio.composeapp.generated.resources.livetv_service_guide_added
import nuvio.composeapp.generated.resources.livetv_service_guide_found
import nuvio.composeapp.generated.resources.livetv_service_guide_help
import nuvio.composeapp.generated.resources.livetv_service_guide_missing
import nuvio.composeapp.generated.resources.livetv_service_guide_none
import nuvio.composeapp.generated.resources.livetv_service_guide_open
import nuvio.composeapp.generated.resources.livetv_service_guide_pick_plan
import nuvio.composeapp.generated.resources.livetv_service_guide_remove
import nuvio.composeapp.generated.resources.livetv_service_guide_scanning
import org.jetbrains.compose.resources.stringResource

/** Builds one of your own groups that copies a TV service's guide (see [SiftTvServices]). */
internal object TvServiceGuide {
    /** One group per service: picking another plan replaces it. The TV uses the same ids. */
    fun groupId(service: SiftTvServices.Service): String = ChannelGroup.CUSTOM_PREFIX + "tvservice-" + service.id

    suspend fun build(service: SiftTvServices.Service, plan: SiftTvServices.Plan): SiftTvServices.Result = withContext(Dispatchers.Default) {
        val user = LiveTvPreferences.currentUserState()
        val locked = LiveTvViewState.list.value.lockedGroupIds
        val shown = LiveTvRepository.displayChannels.value.mapTo(HashSet()) { it.key }
        val health = ChannelPlayChecks.health.value
        val now = LiveTvClock.nowMs()
        val favorites = user.favorites.toHashSet()
        // The playlist's own names: tidied ones may have lost their country or quality.
        val feeds = LiveTvRepository.channels.value.filter {
            it.key in shown && it.key !in user.hiddenChannels && it.groupId !in locked && it.groupId !in user.lockedGroups &&
                !user.hidesPlaylistOf(it) && !ChannelPlayChecks.isDead(it, health, now)
        }.map { SiftTvServices.Feed(it.key, it.name, it.group, it.tvgId, it.key in favorites) }
        SiftTvServices.match(service, plan, feeds).also { result ->
            if (result.matched.isNotEmpty()) {
                LiveTvPreferences.saveServiceGroup(groupId(service), SiftTvServices.title(service, plan), result.matched)
            }
        }
    }
}

/** Pick a TV service and plan; the guide gets a category with its channels, names, numbers and order. */
@Composable
internal fun TvServiceGuideDialog(onOpenGroup: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val user by LiveTvPreferences.userState.collectAsStateWithLifecycle()
    var service by remember { mutableStateOf<SiftTvServices.Service?>(null) }
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SiftTvServices.Result?>(null) }
    var title by remember { mutableStateOf("") }
    fun build(from: SiftTvServices.Service, plan: SiftTvServices.Plan) {
        service = from
        title = SiftTvServices.title(from, plan)
        working = true
        scope.launch {
            result = TvServiceGuide.build(from, plan)
            working = false
        }
    }
    val picked = service
    val built = result
    DialogSurface(
        onDismissRequest = onDismiss,
        title = if (built != null || working) title else picked?.name ?: stringResource(Res.string.livetv_service_guide),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
        ) {
            val small = MaterialTheme.typography.bodySmall
            when {
                working -> Text(stringResource(Res.string.livetv_service_guide_scanning), style = MaterialTheme.typography.bodyMedium)
                built != null && built.matched.isEmpty() -> Text(stringResource(Res.string.livetv_service_guide_none), style = MaterialTheme.typography.bodyMedium)
                built != null -> {
                    Text(stringResource(Res.string.livetv_service_guide_found, built.matched.size, built.total), style = MaterialTheme.typography.bodyMedium)
                    if (built.missing.isNotEmpty()) {
                        Text(stringResource(Res.string.livetv_service_guide_missing, built.missing.joinToString(", ") { it.name }), style = small)
                    }
                }
                picked == null -> {
                    Text(stringResource(Res.string.livetv_service_guide_help), style = small)
                    SiftTvServices.services.forEach { s ->
                        val added = user.customGroups.any { it.id == TvServiceGuide.groupId(s) }
                        DialogOption(
                            text = s.name, selected = added,
                            description = if (added) stringResource(Res.string.livetv_service_guide_added) else null,
                            onClick = { if (s.plans.size == 1 && !added) build(s, s.plans.single()) else service = s },
                        )
                    }
                }
                else -> {
                    Text(stringResource(Res.string.livetv_service_guide_pick_plan), style = small)
                    val current = user.customGroups.firstOrNull { it.id == TvServiceGuide.groupId(picked) }?.name
                    picked.plans.forEach { plan ->
                        DialogOption(text = plan.name, selected = SiftTvServices.title(picked, plan) == current, onClick = { build(picked, plan) })
                    }
                }
            }
        }
        DialogButtons {
            if (picked != null && built == null && !working && user.customGroups.any { it.id == TvServiceGuide.groupId(picked) }) {
                DialogButton(text = stringResource(Res.string.livetv_service_guide_remove), style = DialogButtonStyle.Destructive, onClick = {
                    LiveTvPreferences.deleteCustomGroup(TvServiceGuide.groupId(picked))
                    onDismiss()
                })
            }
            DialogButton(text = stringResource(Res.string.action_close), onClick = onDismiss)
            if (picked != null && built != null && built.matched.isNotEmpty()) {
                DialogButton(text = stringResource(Res.string.livetv_service_guide_open), style = DialogButtonStyle.Primary, onClick = {
                    onOpenGroup(TvServiceGuide.groupId(picked))
                    onDismiss()
                })
            }
        }
    }
}
