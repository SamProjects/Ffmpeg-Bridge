// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
package com.arthenica.ffmpegkit

import android.content.Context
import com.haiwaidao.ffmpegbridge.MediaTools
import com.haiwaidao.ffmpegbridge.mediaTools
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors

class ReturnCode(val value: Int) {
    companion object {
        @JvmStatic fun isSuccess(code: ReturnCode?) = code?.value == 0
        @JvmStatic fun isCancel(code: ReturnCode?) = code?.value == 255
    }
}

enum class SessionState { CREATED, RUNNING, FAILED, COMPLETED }

data class Log(val sessionId: Long, val message: String)
data class Statistics(val sessionId: Long, val time: Double, val videoFrameNumber: Int,
                      val videoFps: Float, val size: Long, val speed: Double)
fun interface LogCallback { fun apply(log: Log) }
fun interface StatisticsCallback { fun apply(statistics: Statistics) }

open class Session(val arguments: Array<String>) {
    val sessionId = counter.incrementAndGet()
    @Volatile var state = SessionState.CREATED
        private set
    @Volatile var returnCode: ReturnCode? = null
        private set
    @Volatile var output = ""
        private set
    @Volatile var failStackTrace: String? = null
        private set
    @Volatile private var current: MediaTools.Session? = null
    @Volatile private var cancelled = false
    val endTime get() = finished
    val createTime = java.util.Date()
    private var finished: java.util.Date? = null
    val duration get() = (finished?.time ?: System.currentTimeMillis()) - createTime.time
    val command get() = arguments.joinToString(" ")
    val logsAsString get() = current?.log().orEmpty()

    fun cancel() {
        cancelled = true
        current?.cancel()
    }

    private val progress = mutableMapOf<String, String>()
    internal var logCallback: LogCallback? = null
    internal var statisticsCallback: StatisticsCallback? = null
    @Volatile var lastReceivedStatistics: Statistics? = null
        private set

    private fun record(line: String) {
        val log = Log(sessionId, line)
        logCallback?.apply(log)
        FFmpegKitConfig.globalLog?.apply(log)
        val key = line.substringBefore('=')
        when (key) {
            "frame", "fps", "total_size", "speed", "out_time_us" ->
                progress[key] = line.substringAfter('=').trim()
            "progress" -> {
                val stats = Statistics(sessionId,
                    (progress["out_time_us"]?.toLongOrNull() ?: 0L) / 1000.0,
                    progress["frame"]?.toIntOrNull() ?: 0,
                    progress["fps"]?.toFloatOrNull() ?: 0f,
                    progress["total_size"]?.toLongOrNull() ?: 0L,
                    progress["speed"]?.removeSuffix("x")?.toDoubleOrNull() ?: 0.0)
                lastReceivedStatistics = stats
                statisticsCallback?.apply(stats)
                FFmpegKitConfig.globalStatistics?.apply(stats)
            }
        }
    }

    internal fun run(probe: Boolean) {
        state = SessionState.RUNNING
        try {
            if (!cancelled) {
                val process = FFmpegKitConfig.engine.start(probe, ::record, *arguments)
                current = process
                if (cancelled) process.cancel()
                process.input().close()
                val text = process.output().bufferedReader().use { it.readText() }
                val exit = process.await()
                output = if (probe) text else process.log() + text
                returnCode = ReturnCode(if (cancelled) 255 else exit)
            } else returnCode = ReturnCode(255)
            state = SessionState.COMPLETED
        } catch (failure: Exception) {
            current?.cancel()
            if (cancelled) {
                returnCode = ReturnCode(255)
                state = SessionState.COMPLETED
            } else {
                failStackTrace = failure.stackTraceToString()
                state = SessionState.FAILED
            }
        } finally {
            finished = java.util.Date()
            FFmpegKitConfig.finish(this)
        }
    }

    private companion object { val counter = AtomicLong() }
}

class FFmpegSession(args: Array<String>) : Session(args)
class FFprobeSession(args: Array<String>) : Session(args)

object FFmpegKitConfig {
    @Volatile internal var globalLog: LogCallback? = null
    @Volatile internal var globalStatistics: StatisticsCallback? = null
    @JvmStatic fun enableLogCallback(callback: LogCallback?) { globalLog = callback }
    @JvmStatic fun enableStatisticsCallback(callback: StatisticsCallback?) { globalStatistics = callback }
    @JvmStatic fun sessionStateToString(state: SessionState) = state.name
    internal lateinit var engine: MediaTools
    internal val executor = Executors.newFixedThreadPool(2)
    private val active = mutableMapOf<Long, Session>()
    private val history = ArrayDeque<Session>()

    @JvmStatic fun initialize(context: Context) { engine = context.mediaTools() }
    @JvmStatic fun initialize(directory: File) { engine = MediaTools(directory) }
    @Synchronized internal fun register(job: Session) { active[job.sessionId] = job }
    @Synchronized internal fun finish(job: Session) {
        active.remove(job.sessionId)
        history.addLast(job)
        if (history.size > 10) history.removeFirst()
    }
    @JvmStatic @Synchronized fun getSessions(): List<Session> = history + active.values
    @JvmStatic fun getSession(id: Long) = getSessions().find { it.sessionId == id }

    @JvmStatic fun parseArguments(command: String): Array<String> {
        val words = mutableListOf<String>()
        val word = StringBuilder()
        var quote: Char? = null
        var escaped = false
        var started = false
        for (c in command) {
            when {
                escaped -> { word.append(c); escaped = false }
                c == '\\' && quote != '\'' -> escaped = true
                c == quote -> quote = null
                quote != null -> word.append(c)
                c == '"' || c == '\'' -> quote = c
                c.isWhitespace() -> {
                    if (started) words.add(word.toString())
                    word.clear()
                    started = false
                    continue
                }
                else -> word.append(c)
            }
            started = true
        }
        require(quote == null && !escaped) { "Unterminated quote or escape" }
        if (started) words.add(word.toString())
        return words.toTypedArray()
    }
}

fun interface FFmpegSessionCompleteCallback {
    fun apply(session: FFmpegSession)
}

object FFmpegKit {
    @JvmStatic fun execute(command: String) =
        executeWithArguments(FFmpegKitConfig.parseArguments(command))

    @JvmStatic fun executeWithArguments(args: Array<String>): FFmpegSession {
        val job = FFmpegSession(args.copyOf())
        FFmpegKitConfig.register(job)
        job.run(false)
        return job
    }

    @JvmStatic fun executeAsync(command: String, callback: FFmpegSessionCompleteCallback,
                                log: LogCallback?, statistics: StatisticsCallback?) =
        executeWithArgumentsAsync(FFmpegKitConfig.parseArguments(command), callback, log, statistics)

    @JvmStatic fun executeAsync(command: String, callback: FFmpegSessionCompleteCallback) =
        executeWithArgumentsAsync(FFmpegKitConfig.parseArguments(command), callback)

    @JvmOverloads @JvmStatic fun executeWithArgumentsAsync(args: Array<String>,
            callback: FFmpegSessionCompleteCallback, log: LogCallback? = null,
            statistics: StatisticsCallback? = null): FFmpegSession {
        val job = FFmpegSession(args.copyOf())
        job.logCallback = log
        job.statisticsCallback = statistics
        FFmpegKitConfig.register(job)
        FFmpegKitConfig.executor.execute {
            job.run(false)
            callback.apply(job)
        }
        return job
    }

    @JvmStatic fun cancel(id: Long) { FFmpegKitConfig.getSession(id)?.cancel() }
    @JvmStatic fun cancel() { FFmpegKitConfig.getSessions().forEach { it.cancel() } }
    @JvmStatic fun listSessions() = FFmpegKitConfig.getSessions().filterIsInstance<FFmpegSession>()
}

fun interface FFprobeSessionCompleteCallback {
    fun apply(session: FFprobeSession)
}

class MediaInformation(val allProperties: org.json.JSONObject) {
    private val format get() = allProperties.optJSONObject("format")
    val filename get() = format?.optString("filename")
    val duration get() = format?.optString("duration")
    val size get() = format?.optString("size")
    val bitrate get() = format?.optString("bit_rate")
    val formatName get() = format?.optString("format_name")
    val streams get() = allProperties.optJSONArray("streams")?.let { streams ->
        List(streams.length()) { streams.getJSONObject(it) }
    }.orEmpty()
}

class MediaInformationSession(args: Array<String>) : Session(args) {
    val mediaInformation: MediaInformation? get() {
        return if (ReturnCode.isSuccess(returnCode)) MediaInformation(org.json.JSONObject(output)) else null
    }
}

fun interface MediaInformationSessionCompleteCallback {
    fun apply(session: MediaInformationSession)
}

object FFprobeKit {
    @JvmStatic fun defaultGetMediaInformationCommandArguments(path: String) =
        arrayOf("-v", "error", "-show_format", "-show_streams", "-show_chapters", "-of", "json", "-i", path)

    @JvmStatic fun getMediaInformation(path: String) =
        getMediaInformationFromCommandArguments(defaultGetMediaInformationCommandArguments(path))

    @JvmStatic fun getMediaInformationFromCommand(command: String) =
        getMediaInformationFromCommandArguments(FFmpegKitConfig.parseArguments(command))

    @JvmStatic fun getMediaInformationFromCommandArguments(args: Array<String>): MediaInformationSession {
        val job = MediaInformationSession(args.copyOf())
        FFmpegKitConfig.register(job)
        job.run(true)
        return job
    }

    @JvmStatic fun getMediaInformationAsync(path: String, callback: MediaInformationSessionCompleteCallback) =
        getMediaInformationFromCommandArgumentsAsync(defaultGetMediaInformationCommandArguments(path), callback)

    @JvmStatic fun getMediaInformationFromCommandAsync(command: String, callback: MediaInformationSessionCompleteCallback) =
        getMediaInformationFromCommandArgumentsAsync(FFmpegKitConfig.parseArguments(command), callback)

    @JvmStatic fun getMediaInformationFromCommandArgumentsAsync(args: Array<String>, callback: MediaInformationSessionCompleteCallback): MediaInformationSession {
        val job = MediaInformationSession(args.copyOf())
        FFmpegKitConfig.register(job)
        FFmpegKitConfig.executor.execute {
            job.run(true)
            callback.apply(job)
        }
        return job
    }

    @JvmStatic fun listMediaInformationSessions() = FFmpegKitConfig.getSessions().filterIsInstance<MediaInformationSession>()
    @JvmStatic fun listFFprobeSessions() = listSessions()

    @JvmStatic fun execute(command: String) =
        executeWithArguments(FFmpegKitConfig.parseArguments(command))

    @JvmStatic fun executeWithArguments(args: Array<String>): FFprobeSession {
        val job = FFprobeSession(args.copyOf())
        FFmpegKitConfig.register(job)
        job.run(true)
        return job
    }

    @JvmStatic fun executeAsync(command: String, callback: FFprobeSessionCompleteCallback) =
        executeWithArgumentsAsync(FFmpegKitConfig.parseArguments(command), callback)

    @JvmStatic fun executeWithArgumentsAsync(args: Array<String>, callback: FFprobeSessionCompleteCallback): FFprobeSession {
        val job = FFprobeSession(args.copyOf())
        FFmpegKitConfig.register(job)
        FFmpegKitConfig.executor.execute {
            job.run(true)
            callback.apply(job)
        }
        return job
    }

    @JvmStatic fun cancel(id: Long) { FFmpegKitConfig.getSession(id)?.cancel() }
    @JvmStatic fun cancel() { FFmpegKitConfig.getSessions().forEach { it.cancel() } }
    @JvmStatic fun listSessions() = FFmpegKitConfig.getSessions().filterIsInstance<FFprobeSession>()
}
