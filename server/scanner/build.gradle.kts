plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

dependencies {
    api(project(":server:shared"))
    api(project(":core:provider"))
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.kotlin.test)
}
