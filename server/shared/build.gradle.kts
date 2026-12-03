plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

dependencies {
    api(project(":core:model"))
    implementation(libs.sqlite.jdbc)

    testImplementation(libs.kotlin.test)
}
