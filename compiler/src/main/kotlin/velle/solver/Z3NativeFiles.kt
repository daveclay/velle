package velle.solver

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Z3's two native libraries, carried as resources at `z3-natives/<platform>/` and unpacked to a
 * temporary folder of their own, once per platform for the life of the process. JavaSMT never
 * unpacks a native library from inside a jar, so [Solver] hands it a loader that loads these files
 * by absolute path, and JavaSMT never searches `java.library.path` or an installed Z3.
 */
internal object Z3NativeFiles {

    /** The two files, in the order they load: Z3 itself, then the Java bindings that link against it by this name. */
    private val libraryNames = listOf("libz3", "libz3java")

    private val unpackedFolders = mutableMapOf<Platform, Path>()

    /** The folder holding this platform's two libraries, or null when the compiler carries none for it. */
    @Synchronized
    fun unpackedFolder(platform: Platform): Path? {
        unpackedFolders[platform]?.let { folder -> return folder }
        val nativeFolder = platform.nativeFolder ?: return null
        val extension = platform.operatingSystem?.libraryExtension ?: return null
        if (libraryNames.any { libraryName -> resourceUrl(nativeFolder, "$libraryName.$extension") == null }) return null
        val folder = unpack(nativeFolder, extension)
        unpackedFolders[platform] = folder
        return folder
    }

    /** The file JavaSMT asks for as "z3" or "libz3", "z3java" or "libz3java". */
    fun libraryFile(folder: Path, platform: Platform, requestedName: String): Path {
        val libraryName = if (requestedName.startsWith("lib")) requestedName else "lib$requestedName"
        return folder.resolve("$libraryName.${platform.operatingSystem?.libraryExtension}")
    }

    private fun resourcePath(nativeFolder: String, fileName: String) = "/z3-natives/$nativeFolder/$fileName"

    private fun resourceUrl(nativeFolder: String, fileName: String) =
        Z3NativeFiles::class.java.getResource(resourcePath(nativeFolder, fileName))

    private fun unpack(nativeFolder: String, extension: String): Path {
        val temporaryFolder = Files.createTempDirectory("velle-z3-")
        temporaryFolder.toFile().deleteOnExit()
        libraryNames.forEach { libraryName -> unpackOne(nativeFolder, "$libraryName.$extension", temporaryFolder) }
        return temporaryFolder
    }

    private fun unpackOne(nativeFolder: String, fileName: String, temporaryFolder: Path) {
        val targetFile = temporaryFolder.resolve(fileName)
        val resourceStream = Z3NativeFiles::class.java.getResourceAsStream(resourcePath(nativeFolder, fileName))
            ?: error("the resource ${resourcePath(nativeFolder, fileName)} was found and then could not be read")
        resourceStream.use { stream -> Files.copy(stream, targetFile, StandardCopyOption.REPLACE_EXISTING) }
        targetFile.toFile().deleteOnExit()
    }
}
