package org.octopusden.octopus.infrastructure.client.commons

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Guards against Feign log levels that leak secrets. `Logger.Level.FULL` and `Logger.Level.HEADERS` log the
 * Authorization header, and `FULL` also logs request and response bodies, so no client may use them.
 */
class FeignLogLevelTest {
    @Test
    fun `no client uses a Feign log level that logs credentials`() {
        val sources = findRepositoryRoot()
            .listFiles { f -> f.isDirectory }
            .orEmpty()
            .map { File(it, "src/main") }
            .filter { it.isDirectory }
            .flatMap { dir ->
                dir
                    .walkTopDown()
                    .filter { it.isFile && it.extension in setOf("kt", "java") }
                    .toList()
            }

        val violations = sources.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                if (FORBIDDEN_LEVEL.containsMatchIn(line)) "${file.path}:${index + 1}: ${line.trim()}" else null
            }
        }

        assertTrue(sources.any { file -> file.readLines().any { it.contains(".logLevel(") } }) {
            "No source file with .logLevel( was scanned, the repository root was probably resolved wrongly"
        }
        assertTrue(violations.isEmpty()) {
            "Log levels FULL and HEADERS log the Authorization header and bodies, use BASIC instead:\n" +
                violations.joinToString("\n")
        }
    }

    private fun findRepositoryRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile
        }
        return checkNotNull(dir) { "settings.gradle.kts not found above ${File("").absolutePath}" }
    }

    private companion object {
        val FORBIDDEN_LEVEL = Regex("""Level\.(FULL|HEADERS)\b""")
    }
}
