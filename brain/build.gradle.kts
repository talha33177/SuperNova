// Nova's brain: plain Kotlin, so it runs (and is tested) on the PC as well as inside the app.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// The terminal chat: nova-chat.cmd in the project folder builds and starts it.
application {
    applicationName = "nova-chat"
    mainClass.set("com.supernova.brain.cli.NovaChatKt")
}

tasks.named<JavaExec>("run") {
    standardInput = System.`in`
    workingDir = rootProject.projectDir
}

tasks.test {
    useJUnit()
}
