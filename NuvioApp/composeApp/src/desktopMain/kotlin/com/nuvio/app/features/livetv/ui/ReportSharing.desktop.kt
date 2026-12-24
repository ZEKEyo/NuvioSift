package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable

/** The PC has no share sheet; the report is copied instead. */
@Composable
internal actual fun rememberReportSharer(): ((title: String, text: String) -> Unit)? = null
