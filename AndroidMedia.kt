// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
package com.haiwaidao.ffmpegbridge

import android.content.Context
import android.media.MediaCodecList
import android.net.Uri
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

fun Context.mediaTools() = MediaTools(File(applicationInfo.nativeLibraryDir))

suspend fun MediaTools.Session.awaitExit(): Int = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    completion().whenComplete { code, error ->
        continuation.resumeWith(if (error == null) Result.success(code) else Result.failure(error))
    }
}

fun MediaTools.Session.progress(intervalMs: Long = 200): Flow<Long> = flow {
    require(intervalMs > 0)
    val done = completion().toCompletableFuture()
    while (!done.isDone) {
        emit(positionUs())
        delay(intervalMs)
    }
    emit(positionUs())
}.distinctUntilChanged()

enum class Preset(val suffix: String, val options: List<String>) {
    AUDIO(".m4a", listOf("-vn", "-c:a", "aac", "-b:a", "192k")),
    COPY(".mkv", listOf("-map", "0", "-c", "copy")),
    VIDEO(".mp4", listOf("-c:v", "mpeg4", "-q:v", "4", "-c:a", "aac"))
}

fun hardwareEncoders(mime: String): List<String> =
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { codec ->
        codec.isEncoder && codec.supportedTypes.any { it.equals(mime, true) } &&
            if (android.os.Build.VERSION.SDK_INT >= 29) codec.isHardwareAccelerated
            else !codec.name.startsWith("OMX.google.") && !codec.name.startsWith("c2.android.")
    }.map { it.name }

/** Staging allows seek-dependent formats to work with nonseekable content providers. */
suspend fun Context.transcode(input: Uri, output: Uri, preset: Preset,
                              preferHardware: Boolean = true,
                              onSession: (MediaTools.Session) -> Unit = {}) = withContext(Dispatchers.IO) {
    require(input != output)
    val folder = createWorkDirectory(cacheDir)
    try {
        val source = File(folder, "input")
        val target = File(folder, "result" + preset.suffix)
        val resolver = contentResolver
        val stream = resolver.openInputStream(input) ?: throw IOException("Cannot open input")
        stream.use { from -> source.outputStream().use { to -> from.copyTo(to) } }
        val tools = mediaTools()
        suspend fun encode(options: List<String>): MediaTools.Session {
            ensureActive()
            val args = listOf("-y", "-i", source.path) + options + target.path
            val job = tools.ffmpeg(*args.toTypedArray())
            try {
                onSession(job)
                job.awaitExit()
                return job
            } finally {
                job.cancel()
            }
        }
        val accelerated = preferHardware && preset == Preset.VIDEO &&
            runCatching { hardwareEncoders("video/avc").isNotEmpty() }.getOrDefault(false)
        val hardware = if (accelerated)
            encode(listOf("-c:v", "h264_mediacodec", "-b:v", "4M", "-c:a", "aac"))
        else null
        val last = if (hardware == null || hardware.awaitExit() != 0) encode(preset.options) else hardware
        if (last.awaitExit() != 0) throw IOException(last.log())
        ensureActive()
        val sink = resolver.openOutputStream(output, "wt") ?: throw IOException("Cannot open output")
        sink.use { to -> target.inputStream().use { from -> from.copyTo(to) } }
        Unit
    } finally {
        folder.deleteRecursively()
    }
}

private fun createWorkDirectory(parent: File): File {
    val folder = File(parent, "avbridge-" + java.util.UUID.randomUUID())
    if (!folder.mkdir()) throw IOException("Cannot create media workspace")
    return folder
}
