plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    api(project(":signer"))
    testImplementation(kotlin("test"))
    testImplementation(libs.coroutines.core)
}
