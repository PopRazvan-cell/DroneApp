plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.kapt) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
}

val jvmModules = listOf(
    ":core:model",
    ":core:mission",
    ":drone:api",
    ":drone:sim",
)

val androidModules = listOf(
    ":app",
    ":core:data",
    ":drone:dji",
)

val allModules = jvmModules + androidModules

tasks.register("ModuleBoundaryTest") {
    group = "verification"
    description = "Verifică faptul că doar modulul drone:dji importă clase DJI."

    val projectRoot = layout.projectDirectory.asFile
    val forbiddenImport = Regex("""^\s*import\s+(?:dji|com\.dji)\.""")
    val ignoredDirectories = setOf("build", ".gradle", ".git", ".idea", ".kotlin")

    doLast {
        val violations = mutableListOf<String>()

        projectRoot.walkTopDown()
            .onEnter { dir ->
                val relative = dir.relativeTo(projectRoot).invariantSeparatorsPath
                relative != "drone/dji" &&
                    !relative.split('/').any { it in ignoredDirectories }
            }
            .filter { file ->
                file.isFile &&
                    (file.extension == "kt" || file.extension == "java") &&
                    file.relativeTo(projectRoot).invariantSeparatorsPath.contains("/src/")
            }
            .forEach { file ->
                file.useLines { lines ->
                    lines.forEachIndexed { index, line ->
                        if (forbiddenImport.containsMatchIn(line)) {
                            val relative = file.relativeTo(projectRoot).invariantSeparatorsPath
                            violations += "$relative:${index + 1}: ${line.trim()}"
                        }
                    }
                }
            }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Clasele DJI pot fi importate numai din modulul drone:dji:\n" +
                    violations.joinToString(separator = "\n"),
            )
        }
    }
}

tasks.register("gateD0") {
    group = "verification"
    description = "Gate D0: boundary DJI, ktlint, detekt, teste JVM și APK debug."

    dependsOn(
        "ModuleBoundaryTest",
        ":app:assembleDebug",
        ":app:testDebugUnitTest",
        ":core:data:testDebugUnitTest",
        ":drone:dji:testDebugUnitTest",
    )
    allModules.forEach { module ->
        dependsOn("$module:ktlintCheck", "$module:detekt")
    }
    jvmModules.forEach { module ->
        dependsOn("$module:test")
    }
}
