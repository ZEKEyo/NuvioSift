package com.nuvio.app.features.livetv.data

/** What the Java heap can still grow by; the guide is only staged on disk when that gets small. */
internal actual fun guideHeadroomBytes(): Long = Runtime.getRuntime().run { maxMemory() - totalMemory() + freeMemory() }

internal actual fun openGuideScratch(): GuideScratch? = null
