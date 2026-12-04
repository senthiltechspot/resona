plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    id("application")
}

kotlin { jvmToolchain(17) }

version = project.property("resonaVersion") as String

// The dashboard shows this (ServerApi.VERSION reads the jar manifest).
tasks.jar {
    manifest { attributes("Implementation-Title" to "Resona Server", "Implementation-Version" to project.version) }
}

application {
    mainClass = "app.resona.server.MainKt"
    applicationName = "resona-server"
}

dependencies {
    implementation(project(":server:shared"))
    implementation(project(":server:scanner"))
    implementation(project(":server:metadata"))
    implementation(project(":server:lyrics"))
    implementation(project(":core:provider"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.compression)
    implementation(libs.jbcrypt)
    runtimeOnly(libs.slf4j.simple)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp)
}

// Native installers with jpackage (bundles a Java runtime, so users need no JDK):
//   ./gradlew :server:server:jpackageInstaller -PinstallerType=deb|rpm|dmg|pkg|msi|exe|app-image
// Each type must be built on its own OS (CI does this on Linux, macOS and Windows runners).
val installerType = (findProperty("installerType") as String?) ?: "app-image"
tasks.register<Exec>("jpackageInstaller") {
    group = "distribution"
    description = "Builds a native installer for this OS with jpackage (-PinstallerType=…)."
    dependsOn("installDist")
    val installDir = layout.buildDirectory.dir("install/resona-server/lib")
    val outDir = layout.buildDirectory.dir("jpackage")
    val appVersion = project.version.toString()
    val mainJar = "server-${project.version}.jar"
    inputs.dir(installDir)
    outputs.dir(outDir)
    doFirst { outDir.get().asFile.apply { deleteRecursively(); mkdirs() } }
    val isWindows = System.getProperty("os.name").lowercase().contains("windows")
    val isMac = System.getProperty("os.name").lowercase().contains("mac")
    // macOS bundle versions can't start with 0: map 0.x.y to 1.x.y inside the bundle only.
    val bundleVersion = appVersion.substringBefore('-').let { v -> if (isMac && v.startsWith("0.")) "1." + v.removePrefix("0.") else v }
    val args = mutableListOf(
        "jpackage",
        "--type", installerType,
        "--name", "resona-server",
        "--app-version", bundleVersion,
        "--vendor", "Resona contributors",
        "--description", "Resona Server — self-hosted music and video streaming",
        "--input", installDir.get().asFile.absolutePath,
        "--main-jar", mainJar,
        "--main-class", "app.resona.server.MainKt",
        "--dest", outDir.get().asFile.absolutePath,
        "--java-options", "-Xmx512m",
    )
    if (installerType != "app-image") args += listOf("--license-file", rootProject.file("server/LICENSE").absolutePath)
    // App icon (packaging/resona-icon.*) for the macOS and Windows installers; on macOS a menu bar
    // app with no Dock icon. Not for deb/rpm: an icon makes jpackage register a desktop menu entry
    // in postinst, which fails on headless servers (no menu directory) and aborts the install.
    val icons = project.file("packaging")
    if (isMac) args += listOf("--icon", File(icons, "resona-icon.icns").absolutePath)
    if (isWindows) args += listOf("--icon", File(icons, "resona-icon.ico").absolutePath)
    if (isMac) args += listOf(
        "--mac-package-name", "Resona Server", "--mac-package-identifier", "app.resona.server",
        "--java-options", "-Dapple.awt.UIElement=true",
    )
    // Windows: the app itself opens no console window (it lives in the system tray); a second
    // launcher, resona-server-cli.exe in the install folder, is for the command line
    // (e.g. `resona-server-cli --recovery-code`) and never shows the tray.
    if (isWindows) args += listOf(
        "--win-menu", "--win-dir-chooser", "--win-shortcut",
        "--add-launcher", "resona-server-cli=" + File(icons, "cli-launcher.properties").absolutePath,
    )
    if (installerType == "deb") args += listOf("--linux-package-name", "resona-server", "--linux-app-category", "sound")
    commandLine(args)
}
