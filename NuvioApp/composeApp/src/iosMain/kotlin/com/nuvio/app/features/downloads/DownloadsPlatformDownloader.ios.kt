package com.nuvio.app.features.downloads

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.convert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.download_failed
import nuvio.composeapp.generated.resources.downloads_error_finalize_file_failed
import nuvio.composeapp.generated.resources.downloads_error_open_partial_file_failed
import nuvio.composeapp.generated.resources.downloads_error_partial_file_not_open
import nuvio.composeapp.generated.resources.downloads_error_write_partial_file_failed
import nuvio.composeapp.generated.resources.network_request_failed_http
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSError
import platform.Foundation.NSDate
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionDownloadDelegateProtocol
import platform.Foundation.NSURLSessionDownloadTask
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskStateCompleted
import platform.Foundation.NSURLSessionTaskStateCanceling
import platform.Foundation.NSURLSessionTaskStateRunning
import platform.Foundation.NSURLSessionTaskStateSuspended
import platform.Foundation.NSUserDefaults
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject
import platform.posix.FILE
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fwrite

private const val DOWNLOAD_REQUEST_TIMEOUT_SECONDS = 60.0
private const val TORRENT_DOWNLOAD_REQUEST_TIMEOUT_SECONDS = 5.0 * 60.0
private const val DOWNLOAD_RESOURCE_TIMEOUT_SECONDS = 24.0 * 60.0 * 60.0
private const val PROGRESS_MIN_INTERVAL_SECONDS = 0.5
private const val PROGRESS_MIN_BYTE_DELTA = 512L * 1024L
private const val BACKGROUND_DOWNLOAD_SESSION_IDENTIFIER = "com.nuvio.app.sift.downloads.background"
private const val WIFI_ONLY_DOWNLOADS_KEY = "nuvio.ios.downloads.wifiOnly"

internal object IosDownloadNetworkSettings {
    var wifiOnly: Boolean
        get() = NSUserDefaults.standardUserDefaults.stringForKey(WIFI_ONLY_DOWNLOADS_KEY)
            ?.toBooleanStrictOrNull() ?: false
        set(value) {
            NSUserDefaults.standardUserDefaults.setObject(value.toString(), forKey = WIFI_ONLY_DOWNLOADS_KEY)
        }
}

private val iosBackgroundDownloads by lazy { IosBackgroundDownloadsDelegate() }
private val backgroundSessionCompletionHandlers = mutableMapOf<String, () -> Unit>()
private val backgroundSessionCompletionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

fun handleDownloadsBackgroundEvents(
    identifier: String,
    completionHandler: () -> Unit,
) {
    if (identifier != BACKGROUND_DOWNLOAD_SESSION_IDENTIFIER) {
        completionHandler()
        return
    }
    backgroundSessionCompletionHandlers[identifier] = completionHandler
    iosBackgroundDownloads.prepareForLaunch {
        DownloadsRepository.ensureLoaded()
    }
}

/** Recreate the stable URLSession during every launch so iOS can reconnect pending tasks. */
fun prepareDownloadsForAppLaunch() {
    iosBackgroundDownloads.prepareForLaunch()
}

private var torrentBackgroundTask: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid
private val backgroundPausedTorrentIds = mutableSetOf<String>()

fun pauseDownloadsForAppBackground() {
    DownloadsRepository.pauseDownloadsWithoutBackgroundSupport()
    val hasActiveTorrent = DownloadsRepository.uiState.value.items.any {
        it.status == DownloadStatus.Downloading && it.torrentSource != null
    }
    if (!hasActiveTorrent || torrentBackgroundTask != UIBackgroundTaskInvalid) return
    torrentBackgroundTask = UIApplication.sharedApplication.beginBackgroundTaskWithName(
        taskName = "nuvio-torrent-downloads",
        expirationHandler = ::pauseTorrentDownloadsForBackground,
    )
}

fun resumeDownloadsForAppForeground() {
    endTorrentBackgroundTask()
    val pausedIds = backgroundPausedTorrentIds.toList()
    backgroundPausedTorrentIds.clear()
    pausedIds.forEach(DownloadsRepository::resumeDownload)
}

private fun pauseTorrentDownloadsForBackground() {
    DownloadsRepository.uiState.value.items
        .filter { it.status == DownloadStatus.Downloading && it.torrentSource != null }
        .forEach { item ->
            backgroundPausedTorrentIds += item.id
            DownloadsRepository.pauseDownload(item.id)
        }
    endTorrentBackgroundTask()
}

private fun endTorrentBackgroundTask() {
    val task = torrentBackgroundTask
    if (task == UIBackgroundTaskInvalid) return
    torrentBackgroundTask = UIBackgroundTaskInvalid
    UIApplication.sharedApplication.endBackgroundTask(task)
}

@OptIn(ExperimentalForeignApi::class)
internal actual object DownloadsPlatformDownloader {
    actual fun start(
        request: DownloadPlatformRequest,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        onFailure: (message: String, httpStatusCode: Int?) -> Unit,
        onPaused: () -> Unit,
    ): DownloadsTaskHandle {
        val relativePath = request.item.musicRelativePath
        val tempPath = "${downloadsDirectoryPath()}/$relativePath.part"
        ensureDownloadParentDirectory(tempPath)
        val partialBytes = fileSizeOrNull(tempPath)?.coerceAtLeast(0L) ?: 0L
        if (
            request.canUseBackgroundSession() &&
            (partialBytes == 0L || iosBackgroundDownloads.hasTask(request.item.id))
        ) {
            return iosBackgroundDownloads.start(
                request = request,
                onProgress = onProgress,
                onSuccess = onSuccess,
                onFailure = onFailure,
            )
        }

        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Default)
        val handle = IosDownloadsTaskHandle(
            job = job,
            continuesInBackground = request.item.torrentSource != null,
        )

        scope.launch {
            val downloadsDirectory = downloadsDirectoryPath()
            val relativePath = request.item.musicRelativePath
            val destinationPath = "$downloadsDirectory/$relativePath"
            val tempPath = "$destinationPath.part"
            ensureDownloadParentDirectory(destinationPath)

            try {
                DownloadSubtitles.prepare(request.item, NSURL.fileURLWithPath(destinationPath).absoluteString!!)
                val torrentSource = request.item.torrentSource
                val totalBytes = if (torrentSource == null) {
                    downloadToDestination(request, tempPath, destinationPath, handle, onProgress)
                } else {
                    transferFromTorrentStream(
                        item = request.item,
                        source = torrentSource,
                        partialBytes = { fileSizeOrNull(tempPath) ?: 0L },
                    ) { streamUrl ->
                        downloadToDestination(
                            request = DownloadPlatformRequest(
                                request.item.copy(sourceUrl = streamUrl, sourceHeaders = emptyMap()),
                            ),
                            tempPath = tempPath,
                            destinationPath = destinationPath,
                            handle = handle,
                            onProgress = onProgress,
                        )
                    }
                }

                val localFileUri = NSURL.fileURLWithPath(destinationPath).absoluteString ?: "file://$destinationPath"
                val finalSize = fileSizeOrNull(destinationPath)
                onSuccess(localFileUri, totalBytes ?: finalSize)
            } catch (_: CancellationException) {
                handle.cancelNativeTask()
            } catch (error: Throwable) {
                val message = error.message ?: runBlocking { getString(Res.string.download_failed) }
                onFailure(message, (error as? IosDownloadHttpStatusException)?.statusCode)
            }
        }

        return handle
    }

    actual fun restoreItem(item: DownloadItem): DownloadItem {
        if (item.status != DownloadStatus.Downloading) return item

        val destinationPath = "${downloadsDirectoryPath()}/${item.musicRelativePath}"
        if (NSFileManager.defaultManager.fileExistsAtPath(destinationPath)) {
            val uri = NSURL.fileURLWithPath(destinationPath).absoluteString ?: "file://$destinationPath"
            val size = fileSizeOrNull(destinationPath)
            return item.copy(
                status = DownloadStatus.Completed,
                localFileUri = uri,
                downloadedBytes = size ?: item.downloadedBytes,
                totalBytes = size ?: item.totalBytes,
                errorMessage = null,
            )
        }

        return if (iosBackgroundDownloads.hasRestorableTask(item.id)) {
            item
        } else {
            val partialBytes = fileSizeOrNull("$destinationPath.part")?.coerceAtLeast(0L) ?: 0L
            item.copy(
                status = DownloadStatus.Paused,
                downloadedBytes = partialBytes,
                totalBytes = item.totalBytes.takeIf { partialBytes > 0L },
                errorMessage = null,
            )
        }
    }

    actual fun removeFile(localFileUri: String?): Boolean {
        if (localFileUri.isNullOrBlank()) return false
        val path = localFileUri.toLocalPath() ?: return false
        if (NSFileManager.defaultManager.fileExistsAtPath(path)) {
            return removePathIfExists(path)
        }

        val fileName = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: return false
        return removePathIfExists("${downloadsDirectoryPath()}/$fileName")
    }

    actual fun removePartialFile(item: DownloadItem): Boolean {
        val destinationPath = "${downloadsDirectoryPath()}/${item.musicRelativePath}"
        DownloadSubtitleStorage(NSURL.fileURLWithPath(destinationPath).absoluteString!!).remove()
        return removePathIfExists("$destinationPath.part")
    }

    actual fun resolveLocalFileUri(localFileUri: String?, item: DownloadItem): String? {
        localFileUri?.toLocalPath()
            ?.takeIf { NSFileManager.defaultManager.fileExistsAtPath(it) }
            ?.let { path ->
                return NSURL.fileURLWithPath(path).absoluteString ?: "file://$path"
            }

        val fileName = item.musicRelativePath.trim().takeIf { it.isNotBlank() }
            ?: localFileUri?.toLocalPath()?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: return null
        val currentPath = "${downloadsDirectoryPath()}/$fileName"
        return if (NSFileManager.defaultManager.fileExistsAtPath(currentPath)) {
            NSURL.fileURLWithPath(currentPath).absoluteString ?: "file://$currentPath"
        } else {
            null
        }
    }

    actual fun openDownloadsDirectory(): Boolean {
        val url = NSURL.fileURLWithPath(downloadsDirectoryPath())
        UIApplication.sharedApplication.openURL(
            url = url,
            options = emptyMap<Any?, Any>(),
            completionHandler = null,
        )
        return true
    }
}

private class IosDownloadsTaskHandle(
    private val job: Job,
    override val continuesInBackground: Boolean,
) : DownloadsTaskHandle {
    private var task: NSURLSessionTask? = null
    private var session: NSURLSession? = null

    fun attach(task: NSURLSessionTask, session: NSURLSession) {
        this.task = task
        this.session = session
    }

    override fun cancel() {
        cancelNativeTask()
        job.cancel()
    }

    fun cancelNativeTask() {
        task?.cancel()
        session?.invalidateAndCancel()
        task = null
        session = null
    }
}

private data class IosBackgroundDownloadCallbacks(
    val fileName: String,
    val onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    val onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
    val onFailure: (message: String, httpStatusCode: Int?) -> Unit,
)

private data class IosBackgroundDownloadFailure(val message: String, val httpStatusCode: Int?)

private data class IosBackgroundDownloadProgress(
    var lastBytes: Long = -1L,
    var lastTimestampSeconds: Double = 0.0,
)

private class IosBackgroundDownloadsTaskHandle(
    val downloadId: String,
) : DownloadsTaskHandle {
    var task: NSURLSessionDownloadTask? = null
    var isPaused = false
    var isCancelled = false

    override val continuesInBackground: Boolean = true

    override fun pause() {
        if (isCancelled || isPaused) return
        isPaused = true
        iosBackgroundDownloads.pause(this)
    }

    override fun cancel() {
        if (isCancelled) return
        isCancelled = true
        iosBackgroundDownloads.cancel(this)
    }
}

/** One persistent session lets iOS own eligible downloads outside the app process. */
@OptIn(ExperimentalForeignApi::class)
private class IosBackgroundDownloadsDelegate : NSObject(), NSURLSessionDownloadDelegateProtocol {
    private val tasksById = mutableMapOf<String, NSURLSessionDownloadTask>()
    private val handlesById = mutableMapOf<String, IosBackgroundDownloadsTaskHandle>()
    private val callbacksById = mutableMapOf<String, IosBackgroundDownloadCallbacks>()
    private val pendingFailures = mutableMapOf<String, IosBackgroundDownloadFailure>()
    private val progressById = mutableMapOf<String, IosBackgroundDownloadProgress>()
    private val finishedTaskIds = mutableSetOf<String>()
    private val prepareCallbacks = mutableListOf<() -> Unit>()

    private var session: NSURLSession? = null
    private var isPreparing = false
    private var isPrepared = false

    fun start(
        request: DownloadPlatformRequest,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        onFailure: (message: String, httpStatusCode: Int?) -> Unit,
    ): DownloadsTaskHandle {
        val downloadId = request.item.id
        handlesById[downloadId]?.let { existing ->
            callbacksById[downloadId] = IosBackgroundDownloadCallbacks(
                fileName = request.item.musicRelativePath,
                onProgress = onProgress,
                onSuccess = onSuccess,
                onFailure = onFailure,
            )
            if (existing.isPaused) {
                existing.isPaused = false
                existing.task?.resume()
            }
            return existing
        }

        val handle = IosBackgroundDownloadsTaskHandle(downloadId)
        val callbacks = IosBackgroundDownloadCallbacks(
            fileName = request.item.musicRelativePath,
            onProgress = onProgress,
            onSuccess = onSuccess,
            onFailure = onFailure,
        )
        callbacksById[downloadId] = callbacks
        handlesById[downloadId] = handle

        val knownTask = tasksById[downloadId]
        val task = knownTask?.takeUnless { it.state == NSURLSessionTaskStateCanceling } ?: run {
            knownTask?.let { staleTask ->
                staleTask.taskDescription = null
                staleTask.cancel()
                tasksById.remove(downloadId)
            }
            val url = NSURL(string = request.sourceUrl)
                ?: error("The download address is invalid")
            val nativeRequest = NSMutableURLRequest(
                uRL = url,
                cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
                timeoutInterval = DOWNLOAD_REQUEST_TIMEOUT_SECONDS,
            ).apply {
                setHTTPMethod("GET")
                val wifiOnly = IosDownloadNetworkSettings.wifiOnly
                setAllowsCellularAccess(!wifiOnly)
                setAllowsExpensiveNetworkAccess(!wifiOnly)
                setAllowsConstrainedNetworkAccess(true)
            }
            backgroundSession().downloadTaskWithRequest(nativeRequest).also { newTask ->
                newTask.taskDescription = downloadId
                tasksById[downloadId] = newTask
            }
        }

        handle.task = task
        if (task.state == NSURLSessionTaskStateSuspended) {
            if (!handle.isPaused) {
                onProgress(task.countOfBytesReceived, task.countOfBytesExpectedToReceive.takeIf { it > 0L })
                task.resume()
            }
        } else if (task.state == NSURLSessionTaskStateRunning) {
            // Reattached transfers keep the last persisted byte count; delegate progress resumes it.
        } else if (task.state != NSURLSessionTaskStateCompleted) {
            onProgress(0L, null)
            task.resume()
        }

        return handle
    }

    fun prepareForLaunch(completion: (() -> Unit)? = null) {
        if (isPrepared) {
            completion?.invoke()
            return
        }
        completion?.let(prepareCallbacks::add)
        if (isPreparing) return

        isPreparing = true
        backgroundSession().getAllTasksWithCompletionHandler { tasks ->
            tasks.orEmpty().filterIsInstance<NSURLSessionDownloadTask>().forEach { task ->
                val downloadId = task.taskDescription?.trim().orEmpty()
                if (downloadId.isBlank()) return@forEach
                if (task.state == NSURLSessionTaskStateCanceling) {
                    task.taskDescription = null
                    task.cancel()
                    return@forEach
                }
                tasksById[downloadId] = task
            }
            isPrepared = true
            isPreparing = false

            tasksById.forEach { (downloadId, task) ->
                if (task.state == NSURLSessionTaskStateRunning || task.state == NSURLSessionTaskStateCompleted) {
                    DownloadsRepository.reattachIosBackgroundDownload(downloadId)
                }
            }

            val callbacks = prepareCallbacks.toList()
            prepareCallbacks.clear()
            callbacks.forEach { it() }
        }
    }

    fun hasRestorableTask(downloadId: String): Boolean =
        tasksById[downloadId]?.state in setOf(
            NSURLSessionTaskStateRunning,
            NSURLSessionTaskStateCompleted,
        )

    fun hasTask(downloadId: String): Boolean = downloadId in tasksById

    fun pause(handle: IosBackgroundDownloadsTaskHandle) {
        // A download can finish at the same time suspend is requested. Keep callbacks attached so
        // that completion can still be committed through the repository if that race is lost.
        handle.task?.suspend()
    }

    fun cancel(handle: IosBackgroundDownloadsTaskHandle) {
        callbacksById.remove(handle.downloadId)
        handlesById.remove(handle.downloadId)
        finishedTaskIds.remove(handle.downloadId)
        val task = tasksById.remove(handle.downloadId) ?: handle.task
        task?.taskDescription = null
        task?.cancel()
        handle.task = null
    }

    override fun URLSession(
        session: NSURLSession,
        downloadTask: NSURLSessionDownloadTask,
        didWriteData: Long,
        totalBytesWritten: Long,
        totalBytesExpectedToWrite: Long,
    ) {
        val downloadId = downloadTask.taskDescription ?: return
        val totalBytes = totalBytesExpectedToWrite.takeIf { it > 0L }
        reportProgress(downloadId, totalBytesWritten, totalBytes)
    }

    override fun URLSession(
        session: NSURLSession,
        downloadTask: NSURLSessionDownloadTask,
        didFinishDownloadingToURL: NSURL,
    ) {
        val downloadId = downloadTask.taskDescription ?: return
        if (callbacksById[downloadId] == null) {
            // A task may finish during relaunch before the app's queue has reattached it.
            tasksById[downloadId] = downloadTask
            DownloadsRepository.reattachIosBackgroundDownload(downloadId)
        }
        val callbacks = callbacksById[downloadId] ?: run {
            removePathIfExists(didFinishDownloadingToURL.path.orEmpty())
            return
        }

        val result = downloadTask.response.toDownloadResult()
        if (result.statusCode !in 200..299) {
            removePathIfExists(didFinishDownloadingToURL.path.orEmpty())
            pendingFailures[downloadId] = IosBackgroundDownloadFailure(
                runBlocking { getString(Res.string.network_request_failed_http, result.statusCode) },
                result.statusCode,
            )
            finishedTaskIds += downloadId
            return
        }

        val directory = downloadsDirectoryPath()
        val partialPath = "$directory/${callbacks.fileName}.part"
        val destinationPath = "$directory/${callbacks.fileName}"
        ensureDownloadParentDirectory(destinationPath)
        val sourcePath = didFinishDownloadingToURL.path
        if (sourcePath.isNullOrBlank()) {
            fail(downloadId, runBlocking { getString(Res.string.downloads_error_finalize_file_failed) })
            finishedTaskIds += downloadId
            return
        }

        removePathIfExists(partialPath)
        val staged = NSFileManager.defaultManager.moveItemAtPath(
            srcPath = sourcePath,
            toPath = partialPath,
            error = null,
        )
        if (!staged) {
            fail(downloadId, runBlocking { getString(Res.string.downloads_error_finalize_file_failed) })
            finishedTaskIds += downloadId
            return
        }

        removePathIfExists(destinationPath)
        val finalized = NSFileManager.defaultManager.moveItemAtPath(
            srcPath = partialPath,
            toPath = destinationPath,
            error = null,
        )
        if (!finalized) {
            fail(downloadId, runBlocking { getString(Res.string.downloads_error_finalize_file_failed) })
            finishedTaskIds += downloadId
            return
        }

        val fileUri = NSURL.fileURLWithPath(destinationPath).absoluteString ?: "file://$destinationPath"
        val totalBytes = resolveTotalBytes(
            startingBytes = 0L,
            isPartialResume = false,
            contentRangeHeader = result.contentRange,
            contentLength = result.contentLength,
        ) ?: fileSizeOrNull(destinationPath)
        finishedTaskIds += downloadId
        runCatching { callbacks.onSuccess(fileUri, totalBytes) }
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didCompleteWithError: NSError?,
    ) {
        val downloadId = task.taskDescription ?: return
        val pendingFailure = pendingFailures.remove(downloadId)
        val callbacks = callbacksById[downloadId]
        if (didCompleteWithError != null && downloadId !in finishedTaskIds) {
            fail(downloadId, didCompleteWithError.localizedDescription)
        } else if (didCompleteWithError == null && downloadId !in finishedTaskIds) {
            fail(downloadId, runBlocking { getString(Res.string.download_failed) })
        }
        cleanup(downloadId)
        pendingFailure?.let { failure ->
            runCatching { callbacks?.onFailure(failure.message, failure.httpStatusCode) }
        }
    }

    override fun URLSessionDidFinishEventsForBackgroundURLSession(session: NSURLSession) {
        val identifier = session.configuration.identifier ?: return
        val completionHandler = backgroundSessionCompletionHandlers.remove(identifier) ?: return
        backgroundSessionCompletionScope.launch { completionHandler() }
    }

    private fun backgroundSession(): NSURLSession {
        session?.let { return it }
        val configuration = NSURLSessionConfiguration.backgroundSessionConfigurationWithIdentifier(
            BACKGROUND_DOWNLOAD_SESSION_IDENTIFIER,
        ).apply {
            timeoutIntervalForRequest = DOWNLOAD_REQUEST_TIMEOUT_SECONDS
            timeoutIntervalForResource = DOWNLOAD_RESOURCE_TIMEOUT_SECONDS
            waitsForConnectivity = true
            allowsCellularAccess = !IosDownloadNetworkSettings.wifiOnly
            allowsExpensiveNetworkAccess = !IosDownloadNetworkSettings.wifiOnly
            allowsConstrainedNetworkAccess = true
            discretionary = false
            sessionSendsLaunchEvents = true
        }
        return NSURLSession.sessionWithConfiguration(
            configuration = configuration,
            delegate = this,
            delegateQueue = NSOperationQueue().apply { maxConcurrentOperationCount = 1 },
        ).also { session = it }
    }

    private fun fail(downloadId: String, message: String, httpStatusCode: Int? = null) {
        runCatching { callbacksById[downloadId]?.onFailure(message, httpStatusCode) }
    }

    private fun cleanup(downloadId: String) {
        callbacksById.remove(downloadId)
        handlesById.remove(downloadId)?.task = null
        tasksById.remove(downloadId)
        progressById.remove(downloadId)
        finishedTaskIds.remove(downloadId)
        pendingFailures.remove(downloadId)
    }

    private fun reportProgress(downloadId: String, downloadedBytes: Long, totalBytes: Long?) {
        val callbacks = callbacksById[downloadId] ?: return
        val progress = progressById.getOrPut(downloadId) { IosBackgroundDownloadProgress() }
        val normalizedBytes = downloadedBytes.coerceAtLeast(0L)
        val now = NSDate().timeIntervalSince1970
        val byteDelta = normalizedBytes - progress.lastBytes
        val timeDelta = now - progress.lastTimestampSeconds
        val reachedEnd = totalBytes != null && normalizedBytes >= totalBytes
        if (
            progress.lastBytes >= 0L &&
            !reachedEnd &&
            byteDelta < PROGRESS_MIN_BYTE_DELTA &&
            timeDelta < PROGRESS_MIN_INTERVAL_SECONDS
        ) {
            return
        }

        progress.lastBytes = normalizedBytes
        progress.lastTimestampSeconds = now
        runCatching { callbacks.onProgress(normalizedBytes, totalBytes) }
    }
}

private fun DownloadPlatformRequest.canUseBackgroundSession(): Boolean {
    // Keep requests needing app-managed headers, subtitles, provider protocols, or media segments
    // on the existing foreground delegate path, where their current behavior is preserved.
    if (
        item.playlistSource != null ||
        sourceHeaders.isNotEmpty() ||
        item.sourceSubtitles.isNotEmpty() ||
        item.subtitleRequests.isNotEmpty() ||
        !sourceUrl.isSupportedDownloadUrl()
    ) {
        return false
    }
    val url = NSURL(string = sourceUrl) ?: return false
    return url.host?.isNotBlank() == true && url.user == null && url.password == null
}

private data class IosDownloadHttpStatusException(val statusCode: Int, override val message: String) : Exception(message)

internal data class IosDownloadResult(
    val statusCode: Int,
    val contentRange: String?,
    val contentLength: Long?,
)

@OptIn(ExperimentalForeignApi::class)
internal class IosDownloadDelegate(
    private val attemptedRangeRequest: Boolean,
    private val resumeFromBytes: Long,
    private val tempPath: String,
    private val onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
) : NSObject(), NSURLSessionDataDelegateProtocol {
    private val completion = CompletableDeferred<IosDownloadResult>()
    private var result: IosDownloadResult? = null
    private var fileError: Throwable? = null
    private var outputFile: CPointer<FILE>? = null
    private var startingBytesForResponse = 0L
    private var bytesWrittenForResponse = 0L
    private var totalBytesForResponse: Long? = null
    private var lastProgressBytes = -1L
    private var lastProgressTimestampSeconds = 0.0

    suspend fun awaitCompletion(): IosDownloadResult = completion.await()

    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveResponse: NSURLResponse,
        completionHandler: (Long) -> Unit,
    ) {
        val httpResponse = didReceiveResponse as? NSHTTPURLResponse
        val statusCode = httpResponse?.statusCode?.toInt() ?: 200
        val nextResult = IosDownloadResult(
            statusCode = statusCode,
            contentRange = httpResponse?.valueForHTTPHeaderField("Content-Range"),
            contentLength = httpResponse
                ?.valueForHTTPHeaderField("Content-Length")
                ?.toLongOrNull()
                ?.takeIf { it > 0L },
        )
        result = nextResult

        if (statusCode in 200..299) {
            val isPartialResume = attemptedRangeRequest && statusCode == 206 && resumeFromBytes > 0L
            startingBytesForResponse = if (isPartialResume) resumeFromBytes else 0L
            bytesWrittenForResponse = 0L
            totalBytesForResponse = resolveTotalBytes(
                startingBytes = startingBytesForResponse,
                isPartialResume = isPartialResume,
                contentRangeHeader = nextResult.contentRange,
                contentLength = nextResult.contentLength,
            )

            outputFile = fopen(tempPath, if (isPartialResume) "ab" else "wb") ?: run {
                fileError = IllegalStateException(runBlocking { getString(Res.string.downloads_error_open_partial_file_failed) })
                null
            }

            reportProgress(startingBytesForResponse, totalBytesForResponse)
        }

        completionHandler(1L)
    }

    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveData: NSData,
    ) {
        val statusCode = result?.statusCode ?: return
        if (statusCode !in 200..299 || fileError != null) return

        val file = outputFile ?: run {
            fileError = IllegalStateException(runBlocking { getString(Res.string.downloads_error_partial_file_not_open) })
            return
        }

        val bytesToWrite = didReceiveData.length.toLong()
        val wrote = fwrite(
            didReceiveData.bytes,
            1.convert(),
            bytesToWrite.convert(),
            file,
        ).toLong()
        if (wrote != bytesToWrite) {
            fileError = IllegalStateException(runBlocking { getString(Res.string.downloads_error_write_partial_file_failed) })
            return
        }
        fflush(file)

        bytesWrittenForResponse += bytesToWrite
        reportProgress(
            downloadedBytes = startingBytesForResponse + bytesWrittenForResponse,
            totalBytes = totalBytesForResponse,
        )
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didCompleteWithError: NSError?,
    ) {
        closeOutputFile()

        if (didCompleteWithError != null) {
            completion.completeExceptionally(
                IllegalStateException(didCompleteWithError.localizedDescription),
            )
            return
        }

        val error = fileError
        if (error != null) {
            completion.completeExceptionally(error)
            return
        }

        val response = result ?: task.response.toDownloadResult()
        if (attemptedRangeRequest && response.statusCode == 206) {
            val expectedSize = parseContentRangeTotal(response.contentRange)
            if (expectedSize == null || fileSizeOrNull(tempPath) != expectedSize) {
                completion.completeExceptionally(
                    IllegalStateException(runBlocking { getString(Res.string.downloads_error_finalize_file_failed) }),
                )
                return
            }
        }

        completion.complete(response)
    }

    override fun URLSessionDidFinishEventsForBackgroundURLSession(session: NSURLSession) {
        val identifier = session.configuration.identifier ?: return
        backgroundSessionCompletionHandlers.remove(identifier)?.invoke()
    }

    private fun closeOutputFile() {
        outputFile?.let { file ->
            fflush(file)
            fclose(file)
        }
        outputFile = null
    }

    private fun reportProgress(
        downloadedBytes: Long,
        totalBytes: Long?,
    ) {
        val normalizedDownloadedBytes = downloadedBytes.coerceAtLeast(0L)
        val now = NSDate().timeIntervalSince1970
        val byteDelta = normalizedDownloadedBytes - lastProgressBytes
        val timeDelta = now - lastProgressTimestampSeconds
        val reachedEnd = totalBytes != null && normalizedDownloadedBytes >= totalBytes

        if (
            lastProgressBytes >= 0L &&
            !reachedEnd &&
            byteDelta < PROGRESS_MIN_BYTE_DELTA &&
            timeDelta < PROGRESS_MIN_INTERVAL_SECONDS
        ) {
            return
        }

        lastProgressBytes = normalizedDownloadedBytes
        lastProgressTimestampSeconds = now
        onProgress(normalizedDownloadedBytes, totalBytes)
    }
}

private fun NSURLResponse?.toDownloadResult(): IosDownloadResult {
    val httpResponse = this as? NSHTTPURLResponse
    return IosDownloadResult(
        statusCode = httpResponse?.statusCode?.toInt() ?: 200,
        contentRange = httpResponse?.valueForHTTPHeaderField("Content-Range"),
        contentLength = httpResponse
            ?.valueForHTTPHeaderField("Content-Length")
            ?.toLongOrNull()
            ?.takeIf { it > 0L },
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun ensureDownloadParentDirectory(path: String) {
    val parent = path.substringBeforeLast('/', missingDelimiterValue = "")
    if (parent.isBlank()) return
    NSFileManager.defaultManager.createDirectoryAtPath(
        path = parent,
        withIntermediateDirectories = true,
        attributes = null,
        error = null,
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun downloadsDirectoryPath(): String {
    val root = NSHomeDirectory().trimEnd('/')
    val path = "$root/Documents/nuvio_downloads"
    NSFileManager.defaultManager.createDirectoryAtPath(
        path = path,
        withIntermediateDirectories = true,
        attributes = null,
        error = null,
    )
    excludeFromBackupOnce(path)
    return path
}

private var downloadsExcludedFromBackup = false

/**
 * Downloads can be many GB and can be downloaded again, so they must not be part of iCloud or
 * computer backups. The flag is set on the folder and covers everything inside it, files that
 * were downloaded before this change included.
 */
@OptIn(ExperimentalForeignApi::class)
private fun excludeFromBackupOnce(path: String) {
    if (downloadsExcludedFromBackup) return
    val excluded = NSURL.fileURLWithPath(path)
        .setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    if (excluded) downloadsExcludedFromBackup = true
}

@OptIn(ExperimentalForeignApi::class)
private fun removePathIfExists(path: String): Boolean {
    if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return true
    return NSFileManager.defaultManager.removeItemAtPath(path, null)
}

@OptIn(ExperimentalForeignApi::class)
private suspend fun downloadToDestination(
    request: DownloadPlatformRequest,
    tempPath: String,
    destinationPath: String,
    handle: IosDownloadsTaskHandle,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
): Long? {
    var resumeFromBytes = fileSizeOrNull(tempPath)?.coerceAtLeast(0L) ?: 0L

    var attemptedRangeRequest = resumeFromBytes > 0L
    var result = performDownloadRequest(
        request = request,
        rangeStart = if (attemptedRangeRequest) resumeFromBytes else null,
        resumeFromBytes = resumeFromBytes,
        tempPath = tempPath,
        handle = handle,
        onProgress = onProgress,
    )

    if (attemptedRangeRequest && result.statusCode == 416) {
        removePathIfExists(tempPath)
        resumeFromBytes = 0L
        attemptedRangeRequest = false
        result = performDownloadRequest(
            request = request,
            rangeStart = null,
            resumeFromBytes = 0L,
            tempPath = tempPath,
            handle = handle,
            onProgress = onProgress,
        )
    }

    if (result.statusCode !in 200..299) {
        throw IosDownloadHttpStatusException(
            result.statusCode,
            runBlocking { getString(Res.string.network_request_failed_http, result.statusCode) },
        )
    }

    val isPartialResume = attemptedRangeRequest && result.statusCode == 206 && resumeFromBytes > 0L
    val startingBytes = if (isPartialResume) resumeFromBytes else 0L
    val totalBytes = resolveTotalBytes(
        startingBytes = startingBytes,
        isPartialResume = isPartialResume,
        contentRangeHeader = result.contentRange,
        contentLength = result.contentLength,
    )

    removePathIfExists(destinationPath)
    val moved = NSFileManager.defaultManager.moveItemAtPath(
        srcPath = tempPath,
        toPath = destinationPath,
        error = null,
    )
    if (!moved) {
        error(runBlocking { getString(Res.string.downloads_error_finalize_file_failed) })
    }
    return totalBytes
}

@OptIn(ExperimentalForeignApi::class)
private suspend fun performDownloadRequest(
    request: DownloadPlatformRequest,
    rangeStart: Long?,
    resumeFromBytes: Long,
    tempPath: String,
    handle: IosDownloadsTaskHandle,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
): IosDownloadResult {
    val url = NSURL(string = request.sourceUrl)
    val requestTimeoutSeconds = if (request.item.torrentSource != null) {
        TORRENT_DOWNLOAD_REQUEST_TIMEOUT_SECONDS
    } else {
        DOWNLOAD_REQUEST_TIMEOUT_SECONDS
    }
    val nativeRequest = NSMutableURLRequest(
        uRL = url,
        cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
        timeoutInterval = requestTimeoutSeconds,
    )
    nativeRequest.setHTTPMethod("GET")
    val wifiOnly = IosDownloadNetworkSettings.wifiOnly
    nativeRequest.setAllowsCellularAccess(!wifiOnly)
    nativeRequest.setAllowsExpensiveNetworkAccess(!wifiOnly)
    nativeRequest.setAllowsConstrainedNetworkAccess(true)
    request.sourceHeaders.forEach { (key, value) ->
        nativeRequest.setValue(value, forHTTPHeaderField = key)
    }
    if (rangeStart != null && rangeStart > 0L) {
        nativeRequest.setValue("bytes=$rangeStart-", forHTTPHeaderField = "Range")
    }

    val delegate = IosDownloadDelegate(
        attemptedRangeRequest = rangeStart != null && rangeStart > 0L,
        resumeFromBytes = resumeFromBytes,
        tempPath = tempPath,
        onProgress = onProgress,
    )
    val configuration = NSURLSessionConfiguration.defaultSessionConfiguration().apply {
        timeoutIntervalForRequest = requestTimeoutSeconds
        timeoutIntervalForResource = DOWNLOAD_RESOURCE_TIMEOUT_SECONDS
        waitsForConnectivity = true
        allowsCellularAccess = !wifiOnly
        allowsExpensiveNetworkAccess = !wifiOnly
        allowsConstrainedNetworkAccess = true
    }
    val session = NSURLSession.sessionWithConfiguration(
        configuration = configuration,
        delegate = delegate,
        delegateQueue = NSOperationQueue().apply {
            maxConcurrentOperationCount = 1
        },
    )
    val task = session.dataTaskWithRequest(nativeRequest)

    handle.attach(task, session)
    onProgress(resumeFromBytes.coerceAtLeast(0L), null)
    task.resume()

    return try {
        delegate.awaitCompletion()
    } finally {
        session.finishTasksAndInvalidate()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun fileSizeOrNull(path: String): Long? {
    val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)
    val value = attrs?.get("NSFileSize")
    return when (value) {
        is Long -> value
        is Number -> value.toLong()
        else -> null
    }
}

private fun String.toLocalPath(): String? {
    val value = trim()
    if (value.startsWith("file:")) {
        return NSURL(string = value).path ?: value.removePrefix("file://")
    }
    return value.takeIf { it.isNotBlank() }
}

private fun resolveTotalBytes(
    startingBytes: Long,
    isPartialResume: Boolean,
    contentRangeHeader: String?,
    contentLength: Long?,
): Long? {
    parseContentRangeTotal(contentRangeHeader)?.let { return it }
    val normalizedLength = contentLength?.takeIf { it > 0L } ?: return null
    return if (isPartialResume && startingBytes > 0L) {
        startingBytes + normalizedLength
    } else {
        normalizedLength
    }
}

private fun parseContentRangeTotal(headerValue: String?): Long? {
    val value = headerValue?.trim().orEmpty()
    if (value.isBlank()) return null
    val slashIndex = value.lastIndexOf('/')
    if (slashIndex == -1 || slashIndex == value.lastIndex) return null
    val totalPart = value.substring(slashIndex + 1).trim()
    if (totalPart == "*") return null
    return totalPart.toLongOrNull()?.takeIf { it > 0L }
}
