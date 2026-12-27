plugins {
    kotlin("jvm") version "2.2.20"
    application
}

group = "velle"

repositories {
    mavenCentral()
}

dependencies {
    // Velle's parser and Model, built from ../velle by the composite build in settings.gradle.kts
    implementation("velle:compiler")
    // The `Money` extension type library (a ServiceLoader type registration, no checking code). Without the library, the Model reads
    // every `Money` field as an unknown type, and the tableau cannot read the amounts in the billing example.
    runtimeOnly("velle:finance")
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
