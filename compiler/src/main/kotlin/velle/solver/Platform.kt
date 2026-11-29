package velle.solver

import java.util.Locale

/** An operating system the compiler can carry Z3 for, with the extension of its native libraries. */
enum class OperatingSystem(val wordsForAnAuthor: String, val folderName: String, val libraryExtension: String) {
    MACOS("macOS", "macos", "dylib"),
    LINUX("Linux", "linux", "so"),
    WINDOWS("Windows", "windows", "dll"),
}

/**
 * The machine the compiler is running on, as Java names it in `os.name` and `os.arch`. The
 * folder of Z3's native files inside the jar is named from it, as `compiler/build.gradle.kts`
 * packs them: `macos-arm64`, `macos-x64`, `linux-arm64`, `linux-x64`, `windows-x64`.
 */
data class Platform(val operatingSystemName: String, val architectureName: String) {

    val operatingSystem: OperatingSystem? = operatingSystemOf(operatingSystemName.lowercase(Locale.ROOT))

    /** "arm64" or "x64", the two architectures Z3 is published for, or null for any other. */
    val architecture: String? = architectureOf(architectureName.lowercase(Locale.ROOT))

    /** "macOS on arm64", or, for a machine the compiler does not know, the names Java gave. */
    val wordsForAnAuthor: String =
        "${operatingSystem?.wordsForAnAuthor ?: operatingSystemName} on ${architecture ?: architectureName}"

    /** The folder inside the jar that would hold Z3's native files for this machine, or null when none could. */
    val nativeFolder: String? =
        if (operatingSystem == null || architecture == null) null else "${operatingSystem.folderName}-$architecture"

    companion object {
        fun current(): Platform = Platform(System.getProperty("os.name"), System.getProperty("os.arch"))

        private fun operatingSystemOf(lowercaseName: String): OperatingSystem? = when {
            lowercaseName.startsWith("mac") -> OperatingSystem.MACOS
            lowercaseName.startsWith("linux") -> OperatingSystem.LINUX
            lowercaseName.startsWith("windows") -> OperatingSystem.WINDOWS
            else -> null
        }

        private fun architectureOf(lowercaseName: String): String? = when (lowercaseName) {
            "aarch64", "arm64" -> "arm64"
            "amd64", "x86_64" -> "x64"
            else -> null
        }
    }
}
