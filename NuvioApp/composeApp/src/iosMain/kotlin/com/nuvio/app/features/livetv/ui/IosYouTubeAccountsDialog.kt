package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController

/** Account chooser and device-code flow shared by NuTube and Music, with separate Keychain scopes. */
@Composable
internal fun IosYouTubeAccountsDialog(
    profile: Int,
    feature: String,
    onDismiss: () -> Unit,
    onAccountChanged: () -> Unit,
) {
    val accounts = remember(profile, feature) { IosYouTubeAccounts(profile, feature) }
    val scope = rememberCoroutineScope()
    val presenter = LocalUIViewController.current
    var rows by remember(profile, feature) { mutableStateOf(accounts.accounts()) }
    var working by remember(profile, feature) { mutableStateOf(false) }
    var activationCode by remember(profile, feature) { mutableStateOf<String?>(null) }
    var activationLink by remember(profile, feature) { mutableStateOf<String?>(null) }
    var error by remember(profile, feature) { mutableStateOf<String?>(null) }
    var signInAttempt by remember(profile, feature) { mutableStateOf(0) }
    var signInJob by remember(profile, feature) { mutableStateOf<Job?>(null) }
    var activationBrowser by remember(profile, feature) { mutableStateOf<SFSafariViewController?>(null) }
    val title = if (feature == "music") "YouTube Music account" else "NuTube account"

    fun closeActivationBrowser() {
        val browser = activationBrowser ?: return
        activationBrowser = null
        browser.dismissViewControllerAnimated(true, null)
    }

    fun cancelSignIn() {
        signInAttempt++
        signInJob?.cancel()
        signInJob = null
        closeActivationBrowser()
        working = false
        activationCode = null
        activationLink = null
    }

    fun startSignIn() {
        if (working) return
        working = true
        error = null
        activationCode = null
        val attempt = ++signInAttempt
        signInJob = scope.launch {
            try {
                rows = accounts.addAccount { code, link ->
                    activationCode = code
                    activationLink = link
                }
                if (rows.any { it.selected && it.id.endsWith("_default") }) {
                    error = "Signed in with your default account. Use Refresh to retry loading channels."
                }
                onAccountChanged()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (attempt != signInAttempt) return@launch
                error = when (failure.message) {
                    "YouTube sign-in was declined." -> "YouTube sign-in was declined."
                    "YouTube sign-in timed out. Try again with a new code." -> "Code expired. Sign in again for a new code."
                    "YouTube did not return any channel profiles for this account." -> "YouTube returned no channel profiles."
                    "YouTube approved sign-in but did not return a refresh token." -> "YouTube approved access but did not enable recurring sign-in."
                    else -> "${accounts.signInStage} failed. Please try again."
                }
            } finally {
                if (attempt == signInAttempt) {
                    activationCode = null
                    activationLink = null
                    closeActivationBrowser()
                    working = false
                    signInJob = null
                }
            }
        }
    }

    fun refresh() {
        if (working) return
        working = true
        error = null
        scope.launch {
            try {
                rows = accounts.refresh()
                onAccountChanged()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = "Couldn’t refresh channels. Your saved account is unchanged."
            } finally {
                working = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            cancelSignIn()
            onDismiss()
        },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "This account is stored securely for this app profile and this feature.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (rows.isEmpty()) Text("No account is signed in.")
                rows.forEach { account ->
                    TextButton(
                        onClick = {
                            accounts.select(account.id)
                            rows = accounts.accounts()
                            error = null
                            onAccountChanged()
                        },
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(
                                (if (account.selected) "✓ " else "") + account.name,
                                maxLines = 1,
                            )
                            if (account.email.isNotBlank()) {
                                Text(
                                    account.email,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                activationCode?.let { code ->
                    Text("Enter $code at youtube.com/activate", style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = {
                        runCatching {
                            val url = requireNotNull(NSURL.URLWithString(activationLink ?: "https://www.youtube.com/activate"))
                            // Keep the device-code poll alive and prevent YouTube's universal link
                            // from handing the activation page to the YouTube app.
                            val browser = SFSafariViewController(uRL = url)
                            activationBrowser = browser
                            presenter.presentViewController(browser, true, null)
                        }
                            .onFailure { error = "Could not open the activation page." }
                    }) { Text("Open activation page") }
                    TextButton(onClick = { cancelSignIn() }) { Text("Cancel sign-in") }
                }
                if (working) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator()
                        Text(if (activationCode == null) "Starting sign-in…" else "Waiting for approval…")
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !working, onClick = { startSignIn() }) {
                Text(if (rows.isEmpty()) "Sign in" else "Add account")
            }
        },
        dismissButton = {
            Row {
                if (rows.any { it.selected }) {
                    TextButton(enabled = !working, onClick = {
                        accounts.signOut()
                        rows = accounts.accounts()
                        error = null
                        onAccountChanged()
                    }) { Text("Sign out") }
                    TextButton(enabled = !working, onClick = { refresh() }) { Text("Refresh") }
                }
                TextButton(onClick = {
                    cancelSignIn()
                    onDismiss()
                }) { Text("Done") }
            }
        },
    )
}
