package com.powertether.app.root

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

interface RootShell {
    suspend fun exec(command: String, timeoutMs: Long = 8_000L): ShellResult
    suspend fun isRootAvailable(): Boolean
}

class ProcessRootShell : RootShell {

    override suspend fun exec(command: String, timeoutMs: Long): ShellResult =
        withContext(Dispatchers.IO) {
            var process: Process? = null
            try {
                process = ProcessBuilder("su", "-c", command).start()
                val stdoutFuture = StringBuilder()
                val stderrFuture = StringBuilder()

                val outThread = Thread {
                    process.inputStream.bufferedReader().use { reader ->
                        stdoutFuture.append(reader.readText())
                    }
                }
                val errThread = Thread {
                    process.errorStream.bufferedReader().use { reader ->
                        stderrFuture.append(reader.readText())
                    }
                }
                outThread.start()
                errThread.start()

                val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    outThread.join(500)
                    errThread.join(500)
                    return@withContext ShellResult(
                        exitCode = -1,
                        stdout = stdoutFuture.toString().trim(),
                        stderr = "Command timed out after ${timeoutMs}ms"
                    )
                }

                outThread.join(1_000)
                errThread.join(1_000)
                ShellResult(
                    exitCode = process.exitValue(),
                    stdout = stdoutFuture.toString().trim(),
                    stderr = stderrFuture.toString().trim()
                )
            } catch (e: Exception) {
                process?.destroyForcibly()
                ShellResult(
                    exitCode = -1,
                    stdout = "",
                    stderr = e.message ?: e.javaClass.simpleName
                )
            }
        }

    override suspend fun isRootAvailable(): Boolean {
        val result = exec("id", timeoutMs = 4_000L)
        return result.isSuccess && result.stdout.contains("uid=0")
    }
}
