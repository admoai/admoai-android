// Compiles the Kotlin code of the "Lead Generation forms" guide in sdk/README.md, as written, against
// the SDK in this repository. Nothing here is shipped: the module exists so a README example that
// stops compiling fails CI (`./gradlew :readme-snippets:compileDebugKotlin`).
//
// A block that starts with `package` is a whole file and is compiled unchanged. A `dependencies { }`
// block is Gradle and is skipped. Any other block is a
// fragment: its imports stay at the top, top-level declarations stay as they are, and statements are
// wrapped in a function.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.leadforms"
    compileSdk = 35
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
    lint { abortOnError = false }
}

val readme = rootProject.file("sdk/README.md")
val snippetsDir = layout.buildDirectory.dir("generated/readme-snippets/kotlin")

val extractReadmeSnippets by tasks.registering {
    inputs.file(readme)
    outputs.dir(snippetsDir)
    doLast {
        val out = snippetsDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val text = readme.readText()
        val start = text.indexOf("\n## Lead Generation forms\n")
        check(start >= 0) { "sdk/README.md has no \"## Lead Generation forms\" section" }
        val end = text.indexOf("\n## ", start + 1).let { if (it < 0) text.length else it }
        val blocks = Regex("```kotlin\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
            .findAll(text.substring(start, end)).map { it.groupValues[1] }
            // A build script block (the dependency lines) is Gradle, not app code.
            .filterNot { it.trimStart().startsWith("dependencies {") }
            .toList()
        check(blocks.isNotEmpty()) { "the Lead Generation guide has no Kotlin block" }
        blocks.forEachIndexed { i, block ->
            val source = if (block.startsWith("package ")) {
                block
            } else {
                val lines = block.lines()
                val imports = lines.filter { it.startsWith("import ") }
                val body = lines.filterNot { it.startsWith("import ") }.joinToString("\n").trim()
                val topLevel = body.startsWith("val ") || body.startsWith("fun ") || body.startsWith("class ") ||
                    body.startsWith("object ")
                buildString {
                    appendLine("package com.example.leadforms.fragment$i")
                    appendLine()
                    imports.forEach { appendLine(it) }
                    appendLine("import com.example.leadforms.*")
                    appendLine()
                    if (topLevel) appendLine(body) else appendLine("fun fragment$i() {\n$body\n}")
                }
            }
            File(out, "Snippet$i.kt").writeText(source)
        }
    }
}

android.sourceSets["main"].java.srcDir(snippetsDir)
tasks.named("preBuild") { dependsOn(extractReadmeSnippets) }

dependencies {
    implementation(project(":sdk"))
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.material3)
    implementation(libs.androidx.ui)
}

// The generated files are README text, laid out for readers: ktlint does not judge them.
configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
    filter { exclude { it.file.path.contains("generated") } }
}
