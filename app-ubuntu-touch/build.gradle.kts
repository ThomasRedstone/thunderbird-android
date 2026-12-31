import java.security.MessageDigest
import java.util.jar.Attributes
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

plugins {
    id(ThunderbirdPlugins.App.jvm)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.compose)
}

version = "0.1.101"

application {
    mainClass.set("net.thunderbird.app.ubuntutouch.MainKt")
}

dependencies {
    implementation(libs.apache.httpclient5)
    implementation(libs.okhttp)
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.dbus.java.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation(libs.jsoup)
    // Compile-time only need: the shared address and Message-ID parsers (used for mailto:) throw its exceptions.
    implementation(libs.mime4j.core)
    runtimeOnly(libs.dbus.java.transport.junixsocket)
    implementation(projects.backend.demo)
    implementation(projects.backend.api)
    implementation(projects.backend.imap)
    implementation(projects.appComposition)
    implementation(projects.mail.common)
    implementation(projects.core.common)
    implementation(projects.core.oauth.api)
    implementation(projects.core.oauth.internal)
    implementation(projects.core.android.account)
    implementation(projects.core.preference.api)
    implementation(projects.feature.settings.general)
    implementation(projects.legacy.syncPush)
    implementation(projects.legacy.sync)
    implementation(projects.legacy.syncStore)
    implementation(projects.legacy.syncCommands)
    implementation(projects.legacy.message)
    implementation(projects.backend.shared)
    implementation(projects.core.android.account)
    implementation(projects.feature.account.storage.api)
    implementation(projects.feature.account.api)
    implementation(projects.feature.notification.api)
    implementation(projects.feature.mail.account.api)
    implementation(projects.feature.mail.folder.api)
    implementation(projects.feature.mail.folder.picker)
    implementation(projects.feature.search.implLegacy)
    implementation(projects.legacy.messageStore)
    implementation(projects.legacy.mailstore)
    implementation(projects.legacy.sqlite)
    implementation(projects.feature.navigation.drawer.api)
    implementation(projects.feature.navigation.drawer.dropdown)
    implementation(projects.feature.account.avatar.api)
    implementation(projects.feature.account.avatar.impl)
    implementation(projects.feature.account.common)
    implementation(projects.feature.account.oauth)
    implementation(projects.feature.account.setup)
    implementation(projects.feature.account.edit)
    implementation(projects.feature.account.server.settings)
    implementation(projects.feature.onboarding.main)
    implementation(projects.feature.onboarding.migration.api)
    implementation(projects.core.android.permissions)
    implementation(projects.feature.autodiscovery.api)
    implementation(projects.mail.protocols.imap)
    // Android ships the XML pull parser that autoconfig uses; on the desktop JVM the app supplies it.
    runtimeOnly(libs.xmlpull)
    runtimeOnly(libs.kxml2)
    implementation(libs.jetbrains.compose.components.resources)
    implementation(libs.koin.compose)
    implementation(libs.koin.compose.viewmodel)
    implementation(projects.feature.mail.message.composer.response)
    implementation(projects.feature.mail.message.composer.ui)
    implementation(projects.feature.mail.message.list.api)
    implementation(projects.feature.mail.message.reader.api)
    implementation(projects.feature.mail.message.reader.impl)
    implementation(projects.core.ui.contract)
    implementation(projects.feature.mail.message.reader.html)
    implementation(projects.core.featureflag)
    implementation(projects.core.file)
    implementation(projects.core.ui.setting.api)
    implementation(projects.core.ui.setting.implDialog)
    implementation(projects.feature.account.profile.api)
    implementation(projects.feature.account.avatar.impl)
    implementation(projects.feature.account.settings.impl)
    implementation(libs.uri)
    implementation(libs.tb.mobile.components.ui.bolt)
    testImplementation(libs.tb.mobile.components.ui.testing)
    testImplementation(libs.jetbrains.compose.ui.test)
    testImplementation(libs.greenmail)
    testImplementation(projects.mail.testing)
    testImplementation(libs.tb.mobile.components.core.logging.testing)
    implementation(
        when (providers.gradleProperty("utTargetArch").orNull) {
            null -> compose.desktop.currentOs
            "arm64" -> "org.jetbrains.compose.desktop:desktop-jvm-linux-arm64:${libs.versions.jetbrainsCompose.get()}"
            else -> error("utTargetArch must be arm64 when set")
        },
    )
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

// Preserve runtime order and every original JAR (including embedded licence notices).
// A target JDK performs jpackage; this task only stages portable JVM bytecode.
tasks.register("stageUtJvmInput") {
    val classpath = configurations.named("runtimeClasspath")
    val appJar = tasks.named<Jar>("jar")
    dependsOn(appJar, classpath)
    inputs.files(appJar, classpath)
    doLast {
        check(providers.gradleProperty("utTargetArch").orNull == "arm64")
        val target = file(providers.gradleProperty("utJvmOutput").get())
        check(!target.exists()) { "Choose an absent utJvmOutput directory" }
        check(target.mkdirs())
        val artifacts = classpath.get().files.filter { it.extension == "jar" }
        val stagedNames = artifacts.map { source ->
            val hash = MessageDigest.getInstance("SHA-256").digest(source.readBytes())
                .joinToString("") { "%02x".format(it) }
            val name = "$hash-${source.name}"
            if (!target.resolve(name).exists()) source.copyTo(target.resolve(name))
            name
        }
        val manifest = Manifest().apply {
            mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            mainAttributes[Attributes.Name.MAIN_CLASS] = application.mainClass.get()
            mainAttributes[Attributes.Name.CLASS_PATH] = stagedNames.joinToString(" ")
        }
        JarOutputStream(target.resolve("mail-demo.jar").outputStream(), manifest).use { output ->
            JarFile(appJar.get().archiveFile.get().asFile).use { input ->
                input.entries().asSequence().filter { it.name != "META-INF/MANIFEST.MF" }.forEach { entry ->
                    output.putNextEntry(JarEntry(entry.name).apply { time = 0 })
                    if (!entry.isDirectory) input.getInputStream(entry).use { it.copyTo(output) }
                    output.closeEntry()
                }
            }
        }
        target.resolve("RUNTIME-CLASSPATH.txt").writeText(stagedNames.joinToString("\n") + "\n")
        val coordinates = classpath.get().resolvedConfiguration.resolvedArtifacts
            .joinToString("\n") { "${it.moduleVersion.id} ${it.file.name}" }
        target.resolve("DEPENDENCIES.txt").writeText(coordinates + "\n")
    }
}

// KMP projects can publish distinct files called api-jvm.jar. Keep all of them in
// desktop distributions and use the same collision-free names in the launcher.
fun File.distributionName(): String {
    val hash = MessageDigest.getInstance("SHA-256").digest(readBytes())
        .joinToString("") { "%02x".format(it) }
    return "$hash-$name"
}

distributions {
    main {
        contents {
            eachFile {
                if (file.extension == "jar") name = file.distributionName()
            }
        }
    }
}

tasks.named<CreateStartScripts>("startScripts") {
    doFirst {
        classpath = files(classpath!!.files.map { file(it.distributionName()) })
    }
}

// Opt-in integration probe: run on a disposable session bus/keyring, or explicitly on the test device.
tasks.register<JavaExec>("secretServiceProbe") {
    dependsOn(tasks.named("testClasses"))
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("net.thunderbird.app.ubuntutouch.SecretServiceProbe")
    providers.gradleProperty("utSecretProbeMode").orNull?.let { args(it) }
}

// Explicit controlled host server for the opt-in enforcing-profile device protocol probe.
tasks.register<JavaExec>("phoneProtocolServer") {
    dependsOn(tasks.named("testClasses"))
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("net.thunderbird.app.ubuntutouch.PhoneProtocolServer")
    providers.gradleProperty("utProtocolHost").orNull?.let { args(it) }
    providers.gradleProperty("utProtocolOutput").orNull?.let { args(it) }
    providers.gradleProperty("utProtocolSecurity").orNull?.let { args(it) }
    providers.gradleProperty("utProtocolFlags").orNull?.let { args(it) }
    providers.gradleProperty("utProtocolReply").orNull?.let { args(it) }
    providers.gradleProperty("utProtocolSent").orNull?.let { args(it) }
}

// Opt-in actual window close regression: requires an isolated synthetic XDG_DATA_HOME and Xvfb.
tasks.register<JavaExec>("desktopDraftCloseProbe") {
    dependsOn(tasks.named("testClasses"))
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("net.thunderbird.app.ubuntutouch.DesktopDraftCloseProbe")
    jvmArgs("-Dskiko.renderApi=SOFTWARE")
    environment("XDG_SESSION_TYPE", "x11")
    environment.remove("WAYLAND_DISPLAY")
    environment.remove("DBUS_SESSION_BUS_ADDRESS")
}

compose.resources {
    packageOfResClass = "net.thunderbird.app.ubuntutouch.resources"
}

// The About screen's version and licence come from the click manifest and the repository LICENSE, so they
// cannot drift from what the click carries. Nothing is fetched.
val generateUtAboutResources = tasks.register("generateUtAboutResources") {
    val manifest = layout.projectDirectory.file("packaging/manifest.json")
    val licence = layout.projectDirectory.file("../LICENSE")
    val output = layout.buildDirectory.dir("generated/utAbout")
    inputs.files(manifest, licence)
    outputs.dir(output)
    doLast {
        fun field(name: String) = Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"")
            .find(manifest.asFile.readText())?.groupValues?.get(1)
            ?: error("packaging/manifest.json has no $name")
        val directory = output.get().asFile
        directory.mkdirs()
        directory.resolve("ut-about.properties")
            .writeText("click=${field("name")}\nversion=${field("version")}\n")
        licence.asFile.copyTo(directory.resolve("UPSTREAM-LICENSE"), overwrite = true)
    }
}
sourceSets.main {
    resources.srcDir(generateUtAboutResources)
}
