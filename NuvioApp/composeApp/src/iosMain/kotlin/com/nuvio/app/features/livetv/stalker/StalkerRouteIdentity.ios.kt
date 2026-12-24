package com.nuvio.app.features.livetv.stalker

import com.nuvio.stalker.StalkerError
import com.nuvio.stalker.StalkerException
import com.nuvio.stalker.StalkerWire

/**
 * Nuvio Sift has no built-in VPN, so everything takes the phone's own network route. Looking for tunnel
 * interfaces (utun…) can't tell more: iPhones keep a few of those up for the system even without a VPN,
 * and that made every portal login fail.
 */
internal const val IOS_DIRECT_STALKER_ROUTE = "OFF:IOS_SYSTEM_ROUTE"

internal fun currentIosStalkerRouteIdentity(): String = IOS_DIRECT_STALKER_ROUTE

internal fun checkIosStalkerRoute(route: String, portalUrl: String?, actualUrl: String) {
    if (route != IOS_DIRECT_STALKER_ROUTE) throw StalkerException(StalkerError.STALE_SESSION)
    if (!iosStalkerUrlsUseSameRoute(portalUrl, actualUrl)) throw StalkerRouteMismatchException()
}

internal fun iosStalkerUrlsUseSameRoute(portalUrl: String?, actualUrl: String): Boolean = runCatching {
    val media = StalkerWire.httpUrl(actualUrl)
    if (media.fragment.isNotEmpty()) return@runCatching false
    if (portalUrl == null) return@runCatching true
    val portal = StalkerWire.httpUrl(portalUrl)
    portal.fragment.isEmpty()
}.getOrDefault(false)
