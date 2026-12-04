
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(ktorLibs.plugins.ktor)
    alias(libs.plugins.kotlin.serialization)
}

group = "com.am24"
version = "1.0.0-SNAPSHOT"

application {
    mainClass = "io.ktor.server.netty.EngineMain"
}

kotlin {
    jvmToolchain(21)
}
dependencies {
    implementation("com.password4j:password4j:1.8.4")
    implementation("org.postgresql:postgresql:42.7.14")
    implementation("com.zaxxer:HikariCP:7.1.0")

    implementation(ktorLibs.client.cio)
    implementation(ktorLibs.client.websockets)
    implementation(ktorLibs.serialization.kotlinx.json)
    implementation(ktorLibs.server.auth)
    implementation(ktorLibs.server.auth.jwt)
    implementation(ktorLibs.server.callId)
    implementation(ktorLibs.server.callLogging)
    implementation(ktorLibs.server.contentNegotiation)
    implementation(ktorLibs.server.core)
    implementation(ktorLibs.server.netty)
    implementation(ktorLibs.server.statusPages)
    implementation(ktorLibs.server.websockets)
    implementation(libs.logback.classic)

    testImplementation(kotlin("test"))
    testImplementation(ktorLibs.server.testHost)
}

tasks.register<JavaExec>("tiingoQuote") {
    group = "application"
    description = "Fetch a single AAPL quote from Tiingo for manual verification."
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.am24.marketdata.cli.TiingoQuoteMainKt")
}

tasks.register<JavaExec>("refreshStockQuote") {
    group = "application"
    description = "Fetch and store one stock quote by asset UUID."
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.am24.marketdata.cli.RefreshStockQuoteMainKt")
}

tasks.register<JavaExec>("bootstrapStockQuotes") {
    group = "application"
    description = "Load initial Tiingo stock quotes into a local in-memory cache."
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.am24.marketdata.cli.BootstrapStockQuotesMainKt")
}

tasks.register<JavaExec>("tiingoWebSocket") {
    group = "application"
    description = "Stream AAPL, MSFT, and NVDA reference prices from Tiingo."
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.am24.marketdata.cli.TiingoWebSocketMainKt")
}
