import javax.xml.parsers.DocumentBuilderFactory
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildRevision = providers.exec {
    workingDir(rootDir)
    commandLine("git", "--no-pager", "rev-parse", "--short=12", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.get().trim().takeIf { it.matches(Regex("[0-9a-f]{12,40}")) }.orEmpty()

android {
    namespace = "com.philippgitpush.kawa"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.philippgitpush.kawa"
        minSdk = 24
        targetSdk = 37
        buildConfigField("String", "BUILD_REVISION", "\"$buildRevision\"")
        versionCode = 16
        versionName = "1.6.1"
    }

    buildTypes {
        debug {
            if (providers.gradleProperty("smokeTest").orNull == "true") {
                applicationIdSuffix = ".smoke"
            }
        }
        release {
            // Smaller, faster-starting release APKs; debug builds are unaffected.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

abstract class GenerateTablerIcons : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val icons: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun generate() {
        val parser = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder()
        val files = icons.get().asFile.listFiles { file -> file.extension == "svg" }!!.sortedBy { it.name }
        val source = buildString {
            appendLine("package com.philippgitpush.kawa.ui")
            appendLine("object KawaIcons {")
            for (file in files) {
                val name = file.nameWithoutExtension
                val svg = parser.parse(file).documentElement
                val filled = svg.getAttribute("fill") == "currentColor"
                val nodes = svg.getElementsByTagName("*")
                require(name.matches(Regex("[A-Z][A-Za-z0-9]*")) && svg.getAttribute("viewBox") == "0 0 24 24" && nodes.length > 0) {
                    "Expected a PascalCase 24x24 Tabler SVG: $file"
                }
                val paths = (0 until nodes.length).joinToString { index ->
                    val node = nodes.item(index)
                    val path = node.attributes.getNamedItem("d")?.nodeValue.orEmpty().trim()
                    require(node.nodeName == "path" && path.matches(Regex("[a-zA-Z0-9., +\\\\s-]+"))) { "Unsupported path in $file" }
                    "\"${path.replace(Regex("\\\\s+"), " ")}\""
                }
                appendLine("    val $name by lazy { tabler(\"$name\", listOf($paths), filled = $filled) }")
            }
            appendLine("}")
        }
        output.file("KawaIcons.kt").get().asFile.writeText(source)
    }
}

val generateTablerIcons = tasks.register<GenerateTablerIcons>("generateTablerIcons") {
    icons.set(layout.projectDirectory.dir("icons/tabler"))
    output.set(layout.buildDirectory.dir("generated/tabler"))
}
androidComponents.onVariants { variant ->
    variant.sources.kotlin?.addGeneratedSourceDirectory(generateTablerIcons, GenerateTablerIcons::output)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")

    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")

    val coilVersion = "3.6.3"
    implementation("io.coil-kt.coil3:coil:$coilVersion")
    implementation("io.coil-kt.coil3:coil-compose:$coilVersion")
    implementation("io.coil-kt.coil3:coil-network-okhttp:$coilVersion")

    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
