// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
package com.haiwaidao.ffmpegbridge

import com.arthenica.ffmpegkit.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList

fun main(args: Array<String>) = runBlocking {
    val directory = File(args[0])
    FFmpegKitConfig.initialize(directory)
    var logs = 0
    var milliseconds = 0.0
    FFmpegKitConfig.enableLogCallback { logs++ }
    FFmpegKitConfig.enableStatisticsCallback { milliseconds = it.time }
    val session = FFmpegKit.execute("-v error -f lavfi -i 'sine=d=0.2' -f null -")
    check(ReturnCode.isSuccess(session.returnCode)) { session.failStackTrace ?: session.output }
    check(logs > 0 && milliseconds > 0)
    FFmpegKitConfig.enableLogCallback(null)
    FFmpegKitConfig.enableStatisticsCallback(null)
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
    val temporary = kotlin.io.path.createTempDirectory().toFile()
    try {
        val first = ByteArrayOutputStream()
        val second = ByteArrayOutputStream()
        check(routes.executeSeekable(temporary,
            "-ss", "0.5", "-f", "s16le", "-ar", "8000", "-i", routes.memory(bytes),
            "-f", "s16le", "-ar", "8000", "-i", routes.memory(bytes.reversedArray()),
            "-map", "0:a", "-c", "copy", "-f", "s16le", routes.output(first),
            "-map", "1:a", "-c", "copy", "-f", "s16le", routes.output(second)) == 0)
        check(first.toByteArray().contentEquals(bytes.copyOfRange(8000, bytes.size)))
        check(second.toByteArray().contentEquals(bytes.reversedArray()))
        check(temporary.listFiles()!!.isEmpty())
    } finally {
        temporary.deleteRecursively()
    }
    println("Command compatibility, Flow, coroutine and memory transfer passed")
}
