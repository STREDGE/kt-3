plugins {
    id("org.jetbrains.kotlin.jvm")
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
val lwjgl = "3.3.4"
dependencies {
    testImplementation(kotlin("test"))
    // headless OpenGL ES (Mesa llvmpipe through EGL) to render the 3D mode in tests
    testImplementation("org.lwjgl:lwjgl:$lwjgl")
    testImplementation("org.lwjgl:lwjgl-egl:$lwjgl")
    testImplementation("org.lwjgl:lwjgl-opengles:$lwjgl")
    testRuntimeOnly("org.lwjgl:lwjgl:$lwjgl:natives-linux")
    testRuntimeOnly("org.lwjgl:lwjgl-opengles:$lwjgl:natives-linux")
}
tasks.test {
    useJUnitPlatform()
    maxHeapSize = "2g"
    systemProperty("java.awt.headless", "true")
    // headless Mesa: no window system, software rasteriser
    environment("EGL_PLATFORM", "surfaceless")
    environment("LIBGL_ALWAYS_SOFTWARE", "true")
    System.getenv("STRICT_DUMP")?.let { environment("STRICT_DUMP", it) }
    systemProperty("kt3.out", rootProject.layout.buildDirectory.dir("shots").get().asFile.absolutePath)
    testLogging { events("failed"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
