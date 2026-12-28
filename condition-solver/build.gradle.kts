plugins {
    kotlin("jvm")
    application
}

group = "velle"

repositories {
    mavenCentral()
}

// The condition solver decides whether a Velle condition can ever hold, by the tableau method, without Z3.
// The module reads the compiler's parser and Model and nothing else of the compiler, and nothing in the
// compiler or the runtime depends on this module.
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
    // The witness search keeps up to 4000 states of the books; on the membership mutants that takes more than Gradle's default of 512 MB.
    maxHeapSize = "1g"
}

// Validates every spec of the repository with Z3 and with the tableau, and writes the differences to reports/validation-comparison.md.
tasks.register<JavaExec>("compareValidation") {
    description = "Compare the validator's diagnostics with Z3 and with the tableau over every spec of the repository"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("conditionsolver.engine.ValidationComparisonKt")
    args("..", "reports/validation-comparison.md")
    maxHeapSize = "4g"
}

tasks.register<JavaExec>("measureWithoutZ3") {
    description = "Compare the validator's diagnostics with the prover, with Z3 behind it and with Z3 answering nothing, to list what removing Z3 loses"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("conditionsolver.engine.ValidationComparisonKt")
    args("..", "reports/validation-without-z3.md", "--without-z3")
    maxHeapSize = "4g"
}
