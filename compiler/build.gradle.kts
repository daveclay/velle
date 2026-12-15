plugins {
    kotlin("jvm")
}

group = "velle"

repositories {
    mavenCentral()
}

// The libraries the skill's jar carries beside the compiler (OQ174): Velle's own extension type
// libraries, the API layer that `velle try` runs a system through, and no store binding.
// `:extensions:finance` and `:apis:json` depend on this project, so they are reached through a
// configuration of their own that nothing here compiles against, never a normal dependency.
val skillLibraries: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

// The solver the validator proves with: Z3, called through JavaSMT (velle.solver.Solver). The Z3
// build is the one JavaSMT names in its own POM and is tested with.
val javaSmtVersion = "7.0.0"
val z3Version = "4.17.0-1009b13"

/** Z3's native files, one pair per platform. They are kept off the classpath and packed as resources by packZ3Natives. */
val z3Natives: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

/** One platform Z3 is carried for: its folder inside the jar, the architecture in Maven's classifier, and the file extension. */
data class NativePlatform(val folder: String, val architecture: String, val extension: String)

// The folder names are read back by velle.solver.Platform, which names the same five.
val nativePlatforms = listOf(
    NativePlatform("macos-arm64", "arm64", "dylib"),
    NativePlatform("macos-x64", "x64", "dylib"),
    NativePlatform("linux-arm64", "arm64", "so"),
    NativePlatform("linux-x64", "x64", "so"),
    NativePlatform("windows-x64", "x64", "dll"),
)

/** The two native files of Z3: the solver itself, and the Java bindings that call it. */
val z3LibraryNames = listOf("libz3", "libz3java")

dependencies {
    implementation("org.sosy-lab:java-smt:$javaSmtVersion") {
        // Annotation-only libraries that nothing reads at run time. spotbugs-annotations is LGPL 2.1,
        // so they are left out, and every jar built from this module carries only permissively
        // licensed code: JavaSMT and SoSy-Lab Common (Apache 2.0), Guava and the libraries it
        // brings (Apache 2.0), checker-qual and animal-sniffer-annotations (MIT), and Z3 (MIT).
        exclude(group = "com.github.spotbugs", module = "spotbugs-annotations")
        exclude(group = "com.google.code.findbugs", module = "jsr305")
    }
    // Z3's Java bindings (package com.microsoft.z3). Its POM has packaging "pom", so the jar is named.
    implementation("org.sosy-lab:javasmt-solver-z3:$z3Version@jar")
    for (platform in nativePlatforms) {
        for (libraryName in z3LibraryNames) {
            z3Natives("org.sosy-lab:javasmt-solver-z3:$z3Version:$libraryName-${platform.architecture}@${platform.extension}")
        }
    }
    testImplementation(kotlin("test"))
    // the compiler's tests read examples/billing/billing.velle, whose amounts are `Money`
    // (Reference §5, extension types): the type library it names
    testImplementation(project(":extensions:finance"))
    skillLibraries(project(":extensions:finance"))
    skillLibraries(project(":apis:json"))
}

tasks.test {
    // A test tagged `slow` runs only when the build is given -PslowTests, as the slow tests of `tools/work test`
    // are; `tools/work finish` runs this module's tests without it.
    val slowTests = providers.gradleProperty("slowTests").isPresent
    useJUnitPlatform {
        if (!slowTests) excludeTags("slow")
    }
    // ProofsHoldAtRunTimeTest runs every example's spec and every survey file
    if (slowTests) {
        inputs.files(rootProject.fileTree("examples") { include("*/*.velle") })
        inputs.dir(rootProject.layout.projectDirectory.dir("working-docs/examples/survey"))
    }
    // SkillJarTest runs skills/velle-design/scripts/velle, which runs the jar
    dependsOn("skillJar")
    // SkillReferenceTest checks the skill's language reference, so an edit to it reruns the tests
    inputs.dir(rootProject.layout.projectDirectory.dir("skills/velle-design/references"))
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

// ── Z3's native files, packed as resources ───────────────────────────────────

// JavaSMT never unpacks a native library from inside a jar, so the compiler carries them as
// resources at z3-natives/<platform>/libz3.<extension> and libz3java.<extension>, and
// velle.solver.Z3NativeLoader unpacks the pair for this machine. The published names carry the
// version and the architecture; each file is renamed to the name its neighbour links against.
val packZ3Natives = tasks.register<Sync>("packZ3Natives") {
    description = "Copy Z3's native files for every platform the compiler runs on into one resource folder"
    into(layout.buildDirectory.dir("z3-native-resources"))
    for (platform in nativePlatforms) {
        for (libraryName in z3LibraryNames) {
            val publishedSuffix = "-$libraryName-${platform.architecture}.${platform.extension}"
            from(z3Natives.filter { nativeFile -> nativeFile.name.endsWith(publishedSuffix) }) {
                into("z3-natives/${platform.folder}")
                rename { "$libraryName.${platform.extension}" }
            }
        }
    }
}

sourceSets.main {
    resources.srcDir(packZ3Natives)
}

// ── The classpath beside compiler.jar ──────────────────────────────────────

// working-docs/examples/survey/check.sh runs compiler.jar, which needs JavaSMT, Z3's Java bindings,
// and the Kotlin standard library beside it. Building the jar writes their paths to
// compiler/build/libs/compiler-classpath.txt, one classpath line the script reads.
val writeCompilerClasspath = tasks.register("writeCompilerClasspath") {
    description = "Write the runtime classpath compiler.jar needs to build/libs/compiler-classpath.txt"
    val runtimeJars = configurations.runtimeClasspath
    val classpathFile = layout.buildDirectory.file("libs/compiler-classpath.txt")
    inputs.files(runtimeJars)
    outputs.file(classpathFile)
    doLast {
        classpathFile.get().asFile.writeText(runtimeJars.get().files.joinToString(File.pathSeparator) { jar -> jar.absolutePath } + "\n")
    }
}

tasks.jar { finalizedBy(writeCompilerClasspath) }

// ── The skill's jar (OQ174) ──────────────────────────────────────────────────

val skillFolder = rootProject.layout.projectDirectory.dir("skills/velle-design")

/** Everything the skill's jar is made of: the compiler, the Kotlin standard library, and the skill's libraries. */
val skillJarContents: FileCollection = files(sourceSets.main.map { mainSourceSet -> mainSourceSet.output }) +
    configurations.runtimeClasspath.get() + skillLibraries

apply(from = rootProject.file("gradle/merged-services.gradle.kts"))

@Suppress("UNCHECKED_CAST")
val writeMergedServices = extra["writeMergedServices"] as (Set<File>, File) -> Unit

val skillServices = tasks.register("skillServices") {
    description = "Merge the META-INF/services files of everything the skill's jar holds, so ServiceLoader finds every type"
    val contents = skillJarContents
    val servicesDirectory = layout.buildDirectory.dir("skill-services")
    inputs.files(contents)
    outputs.dir(servicesDirectory)
    doLast { writeMergedServices(contents.files, servicesDirectory.get().asFile) }
}

// Run by hand after the wiki page changes, never by the tests: SkillJarTest fails while the copy
// in the skill differs from the wiki page, and says to run this.
val copyBestPractices = tasks.register<Copy>("copyBestPractices") {
    description = "Copy wiki/Guides/Best-practices.md into the skill, so the skill carries the best practices of its compiler"
    from(rootProject.layout.projectDirectory.file("wiki/Guides/Best-practices.md"))
    into(skillFolder.dir("references"))
}

tasks.register<Jar>("skillJar") {
    description = "Build skills/velle-design/scripts/velle.jar: the compiler with Z3's native files, the Kotlin standard library, JavaSMT, extensions/finance, and apis/json"
    dependsOn(skillServices)
    destinationDirectory.set(skillFolder.dir("scripts"))
    archiveFileName.set("velle.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    // the whole command, `try` included, starts in the API layer (apis/json, velle.api.VelleCommand)
    manifest { attributes("Main-Class" to "velle.api.VelleCommandKt") }
    from(skillServices)
    from(sourceSets.main.map { mainSourceSet -> mainSourceSet.output }) { exclude("META-INF/services/**") }
    from(skillJarContents.filter { file -> file.isFile }.elements.map { jars -> jars.map { jar -> zipTree(jar) } }) {
        exclude("META-INF/services/**", "META-INF/MANIFEST.MF", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "**/module-info.class")
    }
}

tasks.register("skill") {
    description = "Build the whole skill folder: the jar, and the best practices page copied from the wiki"
    dependsOn("skillJar", copyBestPractices)
}

// ── The condition solver's report commands ───────────────────────────────────

// The type libraries the report commands run with. The billing example's amounts are `Money`, and
// without the finance library the Model reads every `Money` field as a type it does not know.
// `:extensions:finance` depends on this project, so the library is reached through a configuration
// of its own that nothing here compiles against, as the skill's libraries are.
val conditionSolverLibraries: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    conditionSolverLibraries(project(":extensions:finance"))
}

// Run as `./gradlew :compiler:conditionSolver --args="--refusals examples/billing/billing.velle"`.
// The working directory is the root of the repository, so a path in the arguments is read from there.
// velle/conditionsolver/README.md lists the commands.
tasks.register<JavaExec>("conditionSolver") {
    description = "Run the condition solver's report commands (velle.conditionsolver.MainKt) over the Velle examples or one spec"
    mainClass.set("velle.conditionsolver.MainKt")
    classpath = sourceSets.main.get().runtimeClasspath + conditionSolverLibraries
    workingDir = rootProject.projectDir
}
