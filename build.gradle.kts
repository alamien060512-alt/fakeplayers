import org.gradle.api.attributes.java.TargetJvmVersion

plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
    maven("https://repo.extendedclip.com/releases/")
    maven("https://jitpack.io") { content { includeGroup("com.github.MilkBowl") } }
}

val paperVersion = "26.3.build.264-stable"

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    compileOnly("com.github.retrooper:packetevents-spigot:2.15.1") {
        exclude(group = "net.kyori") // use the Adventure that ships with Paper
    }
    compileOnly("net.luckperms:api:5.4")
    compileOnly("me.clip:placeholderapi:2.11.6") { isTransitive = false }
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1") { isTransitive = false }

    implementation("de.kherud:llama:4.1.0") {
        exclude(group = "org.jetbrains", module = "annotations")
    }

    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    // Paper 26.x is compiled for Java 25, so a JDK 25 is needed to read its API.
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

// The plugin itself stays Java 21 source and bytecode.
tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:deprecation")
}

// options.release=21 would otherwise make Gradle reject the Java 25 Paper API.
listOf("compileClasspath", "testCompileClasspath", "testRuntimeClasspath").forEach {
    configurations.named(it) {
        attributes.attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 25)
    }
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("paper-plugin.yml") { expand(props) }
}

tasks.jar {
    archiveClassifier.set("thin")
}

tasks.shadowJar {
    archiveClassifier.set("")
    // Never relocate de.kherud.llama: its JNI symbol names contain the package.
    dependencies {
        exclude(dependency("com.google.code.gson:gson"))
        exclude(dependency("org.slf4j:.*"))
    }
}

tasks.test {
    useJUnitPlatform()
    // Opt-in end-to-end test of the embedded model: -PaiDataDir=/some/dir (downloads ~400 MB into it).
    val aiDataDir = providers.gradleProperty("aiDataDir")
    aiDataDir.orNull?.let { systemProperty("faketab.aiDataDir", it) }
    testLogging.showStandardStreams = aiDataDir.isPresent
}

tasks.build {
    dependsOn(tasks.shadowJar)
}
