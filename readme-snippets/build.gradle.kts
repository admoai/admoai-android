// Compiles, as written, against the SDK in this repository:
// - the Kotlin code of the "Lead Generation forms" and "Preference Collector surveys" guides in
//   sdk/README.md;
// - the Kotlin code of the "Carousel" guide in sdk/README.md (every block there is a whole file in
//   package com.example.carousel, so the listing a reader copies is the listing that compiled);
// - the Kotlin code of the "Save to Wallet" guide in sdk/README.md, whole files too;
// - the "Lead Generation forms" helpers with the survey guide's ```diff blocks applied, as a
//   publisher who follows that guide ends up with;
// - the "Lead Generation forms" guide of the previous release (readme-snippets/previous/), so code
//   written from the last published README keeps building after an upgrade.
// Nothing here is shipped: the module exists so a README example that stops compiling fails CI
// (`./gradlew :readme-snippets:compileDebugKotlin`).
//
// A block that starts with `package` is a whole file and is compiled unchanged (its package moved
// under the listing's own package when the listing is not the current README). A `dependencies { }`
// block is Gradle and is skipped. Any other block is a fragment: its imports stay at the top,
// top-level declarations stay as they are, and statements are wrapped in a function.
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
val previousDir = file("previous")
val snippetsDir = layout.buildDirectory.dir("generated/readme-snippets/kotlin")

val extractReadmeSnippets by tasks.registering {
    inputs.file(readme)
    inputs.dir(previousDir)
    outputs.dir(snippetsDir)
    doLast {
        val out = snippetsDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()

        fun section(text: String, heading: String, from: String): String {
            val start = text.indexOf("\n$heading\n")
            check(start >= 0) { "$from has no \"$heading\" section" }
            val end = text.indexOf("\n## ", start + 1).let { if (it < 0) text.length else it }
            return text.substring(start, end)
        }

        fun blocks(section: String, language: String): List<String> =
            Regex("```$language\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
                .findAll(section).map { it.groupValues[1] }
                // A build script block (the dependency lines) is Gradle, not app code.
                .filterNot { it.trimStart().startsWith("dependencies {") }
                .toList()

        // Writes [kotlin] blocks as sources in package [pkg]; `com.example.leadforms` in them becomes [pkg].
        fun write(kotlin: List<String>, pkg: String, extraImports: List<String> = emptyList()) {
            val dir = File(out, pkg.replace('.', '/')).apply { mkdirs() }
            kotlin.forEachIndexed { i, raw ->
                val block = raw.replace("com.example.leadforms", pkg)
                val source = if (block.startsWith("package ")) {
                    val firstLine = block.substringBefore("\n")
                    val rest = block.substringAfter("\n")
                    buildString {
                        appendLine(firstLine)
                        extraImports.forEach { appendLine("import $it") }
                        append(rest)
                    }
                } else {
                    val lines = block.lines()
                    val imports = lines.filter { it.startsWith("import ") }
                    val body = lines.filterNot { it.startsWith("import ") }.joinToString("\n").trim()
                    val topLevel = body.startsWith("val ") || body.startsWith("fun ") || body.startsWith("class ") ||
                        body.startsWith("object ")
                    buildString {
                        appendLine("package $pkg.fragment$i")
                        appendLine()
                        imports.forEach { appendLine(it) }
                        appendLine("import $pkg.*")
                        extraImports.forEach { appendLine("import $it") }
                        appendLine()
                        if (topLevel) appendLine(body) else appendLine("fun fragment$i() {\n$body\n}")
                    }
                }
                File(dir, "Snippet$i.kt").writeText(source)
            }
        }

        val text = readme.readText()
        val lead = section(text, "## Lead Generation forms", "sdk/README.md")
        val survey = section(text, "## Preference Collector surveys", "sdk/README.md")
        val leadKotlin = blocks(lead, "kotlin")
        check(leadKotlin.isNotEmpty()) { "the Lead Generation guide has no Kotlin block" }
        write(leadKotlin, "com.example.leadforms")

        val surveyKotlin = blocks(survey, "kotlin")
        check(surveyKotlin.isNotEmpty()) { "the Preference Collector guide has no Kotlin block" }
        // Its whole files are in com.example.surveys already; fragments go under it.
        write(surveyKotlin.map { it.replace("com.example.surveys", "com.example.leadforms") }, "com.example.surveys")

        // The Carousel guide: every Kotlin block is a whole file, so none is silently wrapped as a fragment.
        val carousel = section(text, "## Carousel", "sdk/README.md")
        val carouselKotlin = blocks(carousel, "kotlin")
        check(carouselKotlin.isNotEmpty()) { "the Carousel guide has no Kotlin block" }
        check(carouselKotlin.all { it.startsWith("package com.example.carousel") }) {
            "every Kotlin block of the Carousel guide starts with `package com.example.carousel`: a fragment " +
                "would be wrapped in a function and could hide a listing that does not compile as written"
        }
        write(carouselKotlin, "com.example.carousel")

        val walletKotlin = blocks(section(text, "## Save to Wallet", "sdk/README.md"), "kotlin")
        check(walletKotlin.isNotEmpty() && walletKotlin.all { it.startsWith("package com.example.wallet") }) {
            "the Save to Wallet guide has Kotlin blocks, and each starts with `package com.example.wallet`"
        }
        write(walletKotlin, "com.example.wallet")

        // The survey guide's diffs, applied to the Lead Generation helpers they change.
        val patched = leadKotlin.toMutableList()
        val touched = sortedSetOf<Int>()
        blocks(survey, "diff").forEachIndexed { d, diff ->
            val lines = diff.trimEnd('\n').lines()
            val old = lines.filter { !it.startsWith("+") }.joinToString("\n") { it.drop(1) }
            val new = lines.filter { !it.startsWith("-") }.joinToString("\n") { it.drop(1) }
            val hits = patched.indices.filter { patched[it].contains(old) }
            check(hits.size == 1) {
                "diff block $d of the Preference Collector guide matches ${hits.size} Lead Generation blocks, not one"
            }
            patched[hits.single()] = patched[hits.single()].replace(old, new)
            touched += hits.single()
        }
        write(touched.map { patched[it] }, "com.example.surveys.patched", listOf("com.example.leadforms.*"))

        // The previous release's guide, as published.
        val previous = previousDir.listFiles { f -> f.name.endsWith(".md") }.orEmpty().sortedBy { it.name }
        check(previous.isNotEmpty()) { "readme-snippets/previous holds no published guide" }
        previous.forEachIndexed { i, file ->
            val kotlin = blocks(section(file.readText(), "## Lead Generation forms", file.name), "kotlin")
            check(kotlin.isNotEmpty()) { "${file.name} has no Kotlin block" }
            write(kotlin, "com.example.previous$i")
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
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.material3)
    implementation(libs.androidx.ui)
}

// The generated files are README text, laid out for readers: ktlint does not judge them.
configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
    filter { exclude { it.file.path.contains("generated") } }
}
