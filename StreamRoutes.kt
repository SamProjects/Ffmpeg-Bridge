package dev.samprojects.avbridge

import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Named one-input/one-output pipe routes scoped to a command. */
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
