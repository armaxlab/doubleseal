plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

dependencies {
    implementation(project(":wallet"))
    implementation(libs.bouncycastle)
    implementation(libs.coroutines.core)
    runtimeOnly(libs.slf4j.nop)
}

application {
    mainClass.set("io.github.armaxlab.doubleseal.demo.MainKt")
}
