package velle.solver

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What each native library the compiler carries asks of the machine it runs on, read from the
 * library files themselves. The wiki's statement of where the compiler runs, and the messages of
 * [SolverCannotStart], say what these tests find; a new Z3 build that asks for more fails here.
 */
class Z3NativeRequirementsTest {

    private fun resourceBytes(platformFolder: String, fileName: String): ByteArray {
        val resourcePath = "/z3-natives/$platformFolder/$fileName"
        val resourceStream = javaClass.getResourceAsStream(resourcePath) ?: error("the compiler carries no $resourcePath")
        return resourceStream.use { stream -> stream.readBytes() }
    }

    /** The text of a library file, one character per byte, to search for the names it links against. */
    private fun resourceText(platformFolder: String, fileName: String): String =
        String(resourceBytes(platformFolder, fileName), Charsets.ISO_8859_1)

    /** The highest version of a symbol family, such as GLIBC_2.38, that a Linux library asks for. */
    private fun highestVersion(libraryText: String, family: String): List<Int> =
        Regex("(?<![A-Z])${family}_([0-9]+(?:\\.[0-9]+)*)\u0000").findAll(libraryText)
            .map { match -> match.groupValues[1].split('.').map { part -> part.toInt() } }
            .maxWithOrNull(::compareVersions) ?: emptyList()

    private fun compareVersions(first: List<Int>, second: List<Int>): Int {
        val differingPair = first.zip(second).firstOrNull { (firstPart, secondPart) -> firstPart != secondPart }
            ?: return first.size - second.size
        return differingPair.first - differingPair.second
    }

    /** The oldest macOS a Mach-O library loads on: the `minos` of its LC_BUILD_VERSION load command, as major version. */
    private fun oldestMacosMajorVersion(libraryBytes: ByteArray): Int {
        val buffer = ByteBuffer.wrap(libraryBytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xfeedfacf.toInt(), buffer.getInt(0), "a 64-bit Mach-O file")
        val loadCommandCount = buffer.getInt(16)
        var loadCommandOffset = 32
        repeat(loadCommandCount) {
            val loadCommand = buffer.getInt(loadCommandOffset)
            if (loadCommand == LC_BUILD_VERSION) return buffer.getInt(loadCommandOffset + 12) ushr 16
            loadCommandOffset += buffer.getInt(loadCommandOffset + 4)
        }
        error("no LC_BUILD_VERSION load command")
    }

    @Test
    fun `the Linux libraries need glibc 2_38 and the C++ library of GCC 13 or later`() {
        for (platformFolder in listOf("linux-x64", "linux-arm64")) {
            val libraryText = resourceText(platformFolder, "libz3.so")

            assertEquals(listOf(2, 38), highestVersion(libraryText, "GLIBC"), platformFolder)
            assertEquals(listOf(3, 4, 32), highestVersion(libraryText, "GLIBCXX"), platformFolder)
        }
    }

    @Test
    fun `the macOS libraries need macOS 15 or later`() {
        for (platformFolder in listOf("macos-arm64", "macos-x64")) {
            for (fileName in listOf("libz3.dylib", "libz3java.dylib")) {
                assertEquals(15, oldestMacosMajorVersion(resourceBytes(platformFolder, fileName)), "$platformFolder/$fileName")
            }
        }
    }

    @Test
    fun `the Windows library needs Microsoft's Visual C++ runtime`() {
        val libraryText = resourceText("windows-x64", "libz3.dll")

        for (runtimeLibrary in listOf("VCRUNTIME140.dll", "MSVCP140.dll")) {
            assertTrue(runtimeLibrary in libraryText, "libz3.dll links against $runtimeLibrary")
        }
    }

    private companion object {
        const val LC_BUILD_VERSION = 0x32
    }
}
