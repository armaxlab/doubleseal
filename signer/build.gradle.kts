plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

kotlin {
    explicitApi()
}

dependencies {
    api(libs.stellar.sdk)
    testImplementation(kotlin("test"))
    testImplementation(libs.coroutines.core)
}
