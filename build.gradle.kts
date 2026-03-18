
import org.apache.tools.ant.filters.ReplaceTokens

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.plugin.serialization)
    alias(libs.plugins.ktor)
    alias(libs.plugins.axiom.release)
}

group = "com.pswidersk"

version = scmVersion.version

application {
    mainClass = "io.ktor.server.netty.EngineMain"
}

dependencies {
    implementation(libs.bundles.ktor)
    implementation(libs.logback.classic)
    implementation(libs.hikari)
    implementation(libs.postgresql)
    implementation(libs.jbcrypt)
    implementation(libs.angus.mail)
    implementation(libs.angus.activation)

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.kotlin.test.junit)
}

val buildId: String = "${project.version}-${System.currentTimeMillis()}"

tasks.processResources {
    filesMatching(listOf(
        "static/index.html",
        "static/email2print.html",
        "static/api.html",
        "static/login.html",
        "static/forgot-password.html",
        "static/reset-password.html",
        "static/users.html",
        "static/styles.css",
        "static/theme.js"
    )) {
        filter<ReplaceTokens>(
            "tokens" to mapOf(
                "buildId" to buildId
            )
        )
    }
}
