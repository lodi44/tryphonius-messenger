/*
 * Briar Desktop
 * Copyright (C) 2021-2022 The Briar Project
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

@file:Suppress("HardCodedStringLiteral")

buildscript {
    repositories {
        mavenCentral()
        mavenLocal()
        google()
        maven("https://plugins.gradle.org/m2/")
    }

    // keep version here in sync when updating briar
    dependencies {
        classpath("ru.vyarus:gradle-animalsniffer-plugin:2.0.1")
        classpath(files("briar/libs/gradle-witness.jar"))
    }

    // keep version here in sync when updating briar
    extra.apply {
        // when updating kotlin_version, also update briar-desktop/build.gradle.kts kotlin("jvm") and kotlin("kapt")
        set("kotlin_version", "2.1.10") // mind the comment above!
        set("dagger_version", "2.51.1")
        set("okhttp_version", "4.12.0")
        set("jackson_version", "2.13.4")
        set("tor_version", "0.4.9.15")
        set("lyrebird_version", "0.6.2")
        set("jsoup_version", "1.15.3")
        set("bouncy_castle_version", "1.82")
        set("junit_version", "4.13.2")
        set("jmock_version", "2.12.0")
        set("mockwebserver_version", "4.10.0")
        set("onionwrapper_version", "0.1.4")
    }
}

allprojects {
    repositories {
        // Google mirrors Maven Central and answers far more patiently than Central does
        // itself; a release build should not fail because Central replied 429 to a freshly
        // published artefact. Central stays as the fallback for anything the mirror lacks.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            name = "mavenCentralMirror"
        }
        mavenCentral()
        google()
    }
}

// ---------------------------------------------------------------------------
// Local patches for the vendored briar submodule.
//
// The submodule tracks upstream code.briarproject.org, which this project cannot
// push to. Fixes that have to live in bramble are kept as patches under
// patches/ and applied to the submodule's working tree before it is compiled,
// so a fresh clone (and CI) builds exactly what ships here. Applying is
// idempotent: an already patched tree is detected with `git apply --reverse
// --check` and left alone.
// ---------------------------------------------------------------------------
val submoduleDir: File = rootProject.file("briar")
val patchDir: File = rootProject.file("patches")

val applySubmodulePatches by tasks.registering {
    group = "build setup"
    description = "Applies the patches in patches/ to the briar submodule."
    val patches = patchDir.listFiles { file -> file.name.endsWith(".patch") }
        ?.sortedBy { it.name }
        .orEmpty()
    inputs.files(patches)
    // the working tree is not tracked as an output, so always re-check
    outputs.upToDateWhen { false }
    doLast {
        if (!File(submoduleDir, ".git").exists()) {
            logger.warn("briar submodule is not checked out, skipping local patches")
            return@doLast
        }
        for (patch in patches) {
            if (gitApplySucceeds(submoduleDir, patch, reverseCheck = true)) {
                logger.info("${patch.name} is already applied")
                continue
            }
            if (!gitApplySucceeds(submoduleDir, patch, reverseCheck = false)) {
                throw GradleException(
                    "${patch.name} does not apply to the briar submodule; " +
                        "check whether upstream changed the patched code"
                )
            }
            exec(submoduleDir, "git", "apply", patch.absolutePath)
            logger.lifecycle("applied ${patch.name} to the briar submodule")
        }
    }
}

// ---------------------------------------------------------------------------
// Keep the Android-only parts of the vendored submodule out of the checkout.
//
// This project builds a desktop app, so briar-android, bramble-android and the
// mailbox's mailbox-android are never compiled (see settings.gradle.kts). Left
// on disk they cost space and, worse, invite the assumption that an Android
// rule found in them constrains the core - the connection-padding bug came
// from exactly that. They are excluded with `git sparse-checkout` rather than
// deleted, because a deletion only lasts until the next `git submodule update`.
// ---------------------------------------------------------------------------
val submoduleExclusions = listOf(
    "/briar-android/",
    "/bramble-android/",
    "/.idea/runConfigurations/All_tests_in_bramble_android.xml",
    "/.idea/runConfigurations/All_tests_in_briar_android.xml"
)

val mailboxExclusions = listOf(
    "/mailbox-android/",
    "/.run/_mailbox-android_test.run.xml"
)

val excludeSubmodulePaths by tasks.registering {
    group = "build setup"
    description = "Excludes the Android-only modules from the briar submodule checkout."
    // the checkout is not tracked as an output, so always re-check
    outputs.upToDateWhen { false }
    doLast {
        if (!File(submoduleDir, ".git").exists()) {
            logger.warn("briar submodule is not checked out, skipping sparse checkout")
            return@doLast
        }
        excludePaths(submoduleDir, submoduleExclusions, "briar")
        val mailbox = File(submoduleDir, "briar-mailbox")
        if (File(mailbox, ".git").exists()) {
            excludePaths(mailbox, mailboxExclusions, "briar-mailbox")
        }
    }
}

fun excludePaths(dir: File, exclusions: List<String>, label: String) {
    // "/*" includes everything at the root, every entry prefixed with "!"
    // carves a path back out. Without the "!" these would be includes.
    val wanted = (listOf("/*") + exclusions.map { "!$it" }).toSet()
    if (currentSparseCheckoutPatterns(dir).containsAll(wanted)) {
        logger.info("$label: Android-only paths are already excluded")
        return
    }
    exec(dir, "git", "sparse-checkout", "set", "--no-cone", *wanted.toTypedArray())
    logger.lifecycle("$label: excluded Android-only paths from the checkout")
}

fun currentSparseCheckoutPatterns(dir: File): Set<String> {
    val process = ProcessBuilder("git", "sparse-checkout", "list")
        .directory(dir)
        .redirectErrorStream(true)
        .start()
    val out = process.inputStream.bufferedReader().readText()
    // exits non-zero when the worktree is not sparse at all, which is the
    // normal state of a fresh clone
    if (process.waitFor() != 0) return emptySet()
    return out.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}

fun gitApplySucceeds(dir: File, patch: File, reverseCheck: Boolean): Boolean {
    val args = mutableListOf("git", "apply")
    if (reverseCheck) args.add("--reverse")
    args.add("--check")
    args.add(patch.absolutePath)
    val process = ProcessBuilder(args).directory(dir)
        .redirectErrorStream(true)
        .start()
    process.inputStream.readBytes()
    return process.waitFor() == 0
}

fun exec(dir: File, vararg args: String) {
    val process = ProcessBuilder(*args).directory(dir)
        .inheritIO()
        .start()
    if (process.waitFor() != 0) {
        throw GradleException("command failed: ${args.joinToString(" ")}")
    }
}

// bramble is compiled before the desktop module, so the patches have to be in
// place - and the Android-only sources out of the way - before any of its
// sources are built.
gradle.projectsEvaluated {
    for (path in listOf(":bramble-api", ":bramble-core")) {
        rootProject.project(path).tasks.matching { it.name.startsWith("compile") }
            .configureEach { dependsOn(excludeSubmodulePaths, applySubmodulePatches) }
    }
}
