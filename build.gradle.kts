import org.gradle.api.attributes.Bundling

plugins {
    base
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val ktlint = configurations.create("ktlint") {
    isCanBeConsumed = false
    attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.SHADOWED))
}

dependencies {
    add(ktlint.name, libs.ktlint.cli)
}

val kotlinSources = listOf("*.kts", "app/*.kts", "app/src/**/*.kt")

val ktlintCheck = tasks.register<JavaExec>("ktlintCheck") {
    group = "verification"
    description = "Checks formatting of Kotlin sources and Gradle Kotlin scripts."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    args(kotlinSources)
}

tasks.register<JavaExec>("ktlintFormat") {
    group = "formatting"
    description = "Formats Kotlin sources and Gradle Kotlin scripts."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    args(listOf("--format") + kotlinSources)
}

tasks.check {
    dependsOn(ktlintCheck, ":app:testDebugUnitTest", ":app:lintDebug")
}
