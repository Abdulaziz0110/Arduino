plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    // tizimda avr-gcc bo'lsa integratsion testlar ham ishlaydi
    systemProperty("avr.toolchain", System.getenv("AVR_TOOLCHAIN_ROOT")?.takeIf { it.isNotBlank() } ?: "")
    systemProperty("avr.core", System.getenv("AVR_CORE_ROOT")?.takeIf { it.isNotBlank() } ?: "")
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = false }
}
