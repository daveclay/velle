plugins {
    kotlin("jvm")
    application
}

group = "velle"

repositories {
    mavenCentral()
}

// The prover decides whether a Velle condition can ever hold, by the tableau method. The module reads the
// compiler's parser, Model and runtime, and the compiler finds the module at run time through ServiceLoader
// (velle.proof.ConditionEngines), so no code of the compiler names a class of this module.
dependencies {
    implementation(project(":compiler"))
    // The `Money` extension type library (a ServiceLoader type registration, no checking code). Without the library, the Model reads
    // every `Money` field as an unknown type, and the tableau cannot read the amounts in the billing example.
    runtimeOnly(project(":extensions:finance"))
    testImplementation(kotlin("test"))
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

application {
    mainClass.set("conditionsolver.MainKt")
}

tasks.test {
    useJUnitPlatform()
}

// Validates every spec of the repository with the prover, and writes each spec's diagnostics and time to reports/corpus-validation.md.
tasks.register<JavaExec>("validateCorpus") {
    description = "Validate every spec of the repository with the prover, and write each spec's diagnostics and the time each took"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("conditionsolver.engine.CorpusValidationKt")
    args("..", "reports/corpus-validation.md")
    maxHeapSize = "4g"
}
