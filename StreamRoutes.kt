// SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
package com.haiwaidao.ffmpegbridge

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Single-use pipe routes with optional seekable file staging. */
class StreamRoutes(private val tools: MediaTools) {
    private val inputs = ConcurrentHashMap<String, InputStream>()
    private val outputs = ConcurrentHashMap<String, OutputStream>()

    fun input(stream: InputStream): String {
        val url = "ffkitstream:input/${UUID.randomUUID()}"
        inputs[url] = stream
        return url
    }

    fun output(stream: OutputStream): String {
        val url = "ffkitstream:output/${UUID.randomUUID()}"
        outputs[url] = stream
        return url
    }

    fun memory(bytes: ByteArray): String {
        val url = "ffkitmem:input/${UUID.randomUUID()}"
        inputs[url] = bytes.inputStream()
        return url
    }

    @Synchronized fun unregister(url: String) {
        inputs.remove(url)
        outputs.remove(url)
    }

    /** Finite streams only. Use explicit muxer names for staged outputs. */
    fun executeSeekable(cache: File, vararg arguments: String): Int {
        val sources = linkedMapOf<String, InputStream>()
        val sinks = linkedMapOf<String, OutputStream>()
        val routes = arguments.filter { it.startsWith("ffkitstream:") || it.startsWith("ffkitmem:") }
        require(routes.isNotEmpty())
        synchronized(this) {
            for (key in routes) {
                val source = inputs[key]
                if (source != null) {
                    sources[key] = source
                } else {
                    require(key !in sinks) { "Duplicate output route" }
                    sinks[key] = requireNotNull(outputs[key]) { "Unknown or consumed route" }
                }
            }
            routes.forEach { unregister(it) }
        }
        val directory = File(cache, "avroute-${UUID.randomUUID()}")
        check(directory.mkdir()) { "Cannot create route workspace" }
        try {
            val files = routes.distinct().associateWith { File(directory, UUID.randomUUID().toString()) }
            for ((key, stream) in sources) {
                files.getValue(key).outputStream().use { stream.copyTo(it) }
            }
            val command = arguments.map { files[it]?.absolutePath ?: it }.toTypedArray()
            val job = tools.ffmpeg(*command)
            try {
                job.input().close()
                job.output().use { output ->
                    val buffer = ByteArray(32768)
                    while (output.read(buffer) != -1) {
                        // Only registered sinks receive command results.
                    }
                }
                val code = job.await()
                if (code != 0) return code
                for (key in sinks.keys) check(files.getValue(key).isFile)
                for ((key, stream) in sinks) {
                    files.getValue(key).inputStream().use { it.copyTo(stream) }
                }
                return code
            } finally {
                job.cancel()
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    fun execute(vararg arguments: String): Int {
        val input: InputStream
        val output: OutputStream
        val command: Array<String>
        synchronized(this) {
            val inputUrl = arguments.single { inputs.containsKey(it) }
            val outputUrl = arguments.single { outputs.containsKey(it) }
            require(arguments.count { it.startsWith("ffkitstream:") || it.startsWith("ffkitmem:") } == 2)
            input = inputs.remove(inputUrl)!!
            output = outputs.remove(outputUrl)!!
            command = arguments.map {
                when (it) {
                    inputUrl -> "pipe:0"
                    outputUrl -> "pipe:1"
                    else -> it
                }
            }.toTypedArray()
        }
        return tools.transfer(input, output, *command)
    }
}
