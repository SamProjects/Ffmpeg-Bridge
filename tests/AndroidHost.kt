// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
package dev.samprojects.avbridge

import com.arthenica.ffmpegkit.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList

fun main(args: Array<String>) = runBlocking {
    val directory = File(args[0])
    FFmpegKitConfig.initialize(directory)
    val session = FFmpegKit.execute("-v error -f lavfi -i 'sine=d=0.2' -f null -")
    check(ReturnCode.isSuccess(session.returnCode)) { session.failStackTrace ?: session.output }
    check(FFprobeKit.execute("-version").output.contains("ffprobe"))
    val tools = MediaTools(directory)
    val job = tools.ffmpeg("-f", "lavfi", "-i", "sine=d=1", "-f", "null", "-")
    val progress = async { job.progress(10).toList() }
    check(job.awaitExit() == 0)
    check(progress.await().last() > 0)
    val routes = StreamRoutes(tools)
    val bytes = ByteArray(65536) { it.toByte() }
    val result = ByteArrayOutputStream()
    check(routes.execute("-f", "s16le", "-ar", "8000", "-i", routes.memory(bytes),
        "-f", "s16le", routes.output(result)) == 0)
    check(bytes.contentEquals(result.toByteArray()))
    println("Command compatibility, Flow, coroutine and memory transfer passed")
}
