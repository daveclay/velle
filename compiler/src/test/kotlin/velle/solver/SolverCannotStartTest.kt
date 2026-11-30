package velle.solver

import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * What an author is told when the solver cannot run on their machine. Each case goes through
 * [Solver.start] with the machine it names: a machine the compiler carries no library for, or one
 * whose library this machine cannot load, which is what an old glibc or a missing Visual C++
 * runtime gives on the machine itself.
 */
class SolverCannotStartTest {

    private fun cannotStartMessage(platform: Platform): String =
        assertIs<SolverStart.CannotStart>(Solver.start(platform), "the solver started for ${platform.wordsForAnAuthor}").message

    /** A platform of [operatingSystemName] whose library this machine cannot load, or null when this machine could load every one. */
    private fun platformThisMachineCannotLoad(operatingSystemName: String, architectureNames: List<String>): Platform? {
        val thisMachine = Platform.current().nativeFolder
        return architectureNames
            .map { architectureName -> Platform(operatingSystemName, architectureName) }
            .firstOrNull { platform -> platform.nativeFolder != thisMachine }
    }

    /** The message up to the system's own reason, which differs from one machine to another, and that reason's line. */
    private fun splitAtTheSystemsReason(message: String): Pair<String, String> =
        message.substringBefore("\n") to message.substringAfter("\n")

    @Test
    fun `a machine the compiler carries no library for is named, with where the compiler runs`() {
        assertEquals(
            "The Velle compiler cannot run on this machine, SunOS on sparcv9. " +
                "It proves a spec with the Z3 solver, which it carries for other machines only. " +
                "It runs on macOS 15 or later on Apple and Intel processors, on Linux on x64 and arm64, and on Windows on x64.",
            cannotStartMessage(Platform("SunOS", "sparcv9")),
        )
    }

    @Test
    fun `Windows on an Arm processor is a machine the compiler carries no library for`() {
        assertEquals(
            "The Velle compiler cannot run on this machine, Windows on arm64. " +
                "It proves a spec with the Z3 solver, which it carries for other machines only. " +
                "It runs on macOS 15 or later on Apple and Intel processors, on Linux on x64 and arm64, and on Windows on x64.",
            cannotStartMessage(Platform("Windows 11", "aarch64")),
        )
    }

    @Test
    fun `a Linux library that does not load says Linux needs glibc 2_38 or later`() {
        val platform = platformThisMachineCannotLoad("Linux", listOf("amd64", "aarch64"))
        assumeTrue(platform != null, "this machine can load the Linux libraries")

        val (fixedText, systemsReason) = splitAtTheSystemsReason(cannotStartMessage(platform!!))

        assertEquals(
            "The Velle compiler cannot start the Z3 solver it proves a spec with on this machine, ${platform.wordsForAnAuthor}. " +
                "Nothing in the spec caused this. On Linux the solver needs glibc 2.38 or later, which Ubuntu 24.04 and later have.",
            fixedText,
        )
        assertTrue(systemsReason.startsWith("The system said: ") && systemsReason.length > "The system said: ".length, systemsReason)
    }

    @Test
    fun `a Windows library that does not load says Windows needs the Visual C++ runtime`() {
        val platform = platformThisMachineCannotLoad("Windows 11", listOf("amd64"))
        assumeTrue(platform != null, "this machine can load the Windows libraries")

        val (fixedText, systemsReason) = splitAtTheSystemsReason(cannotStartMessage(platform!!))

        assertEquals(
            "The Velle compiler cannot start the Z3 solver it proves a spec with on this machine, Windows on x64. " +
                "Nothing in the spec caused this. On Windows the solver needs Microsoft's Visual C++ Redistributable for x64 installed.",
            fixedText,
        )
        assertTrue(systemsReason.startsWith("The system said: "), systemsReason)
    }

    @Test
    fun `a macOS library that does not load says macOS needs version 15 or later`() {
        val platform = platformThisMachineCannotLoad("Mac OS X", listOf("x86_64", "aarch64"))
        assumeTrue(platform != null, "this machine can load the macOS libraries")

        val (fixedText, systemsReason) = splitAtTheSystemsReason(cannotStartMessage(platform!!))

        assertEquals(
            "The Velle compiler cannot start the Z3 solver it proves a spec with on this machine, ${platform.wordsForAnAuthor}. " +
                "Nothing in the spec caused this. On macOS the solver needs macOS 15 or later.",
            fixedText,
        )
        assertTrue(systemsReason.startsWith("The system said: "), systemsReason)
    }
}
