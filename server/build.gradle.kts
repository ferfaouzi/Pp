plugins {
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
application { mainClass.set("tn.tunisoum.server.MainKt"); applicationName = "tunisoum-server" }
// Le catalogue de l'application sert aussi au serveur : une seule liste de catégories.
tasks.processResources { from(rootProject.file("app/src/main/assets/catalog.json")) }
dependencies {
    implementation(project(":domain"))
    implementation(libs.serialization.json); implementation(libs.coroutines.core)
    implementation(libs.ktor.server.core); implementation(libs.ktor.server.cio); implementation(libs.ktor.server.content)
    implementation(libs.ktor.server.status); implementation(libs.ktor.server.headers); implementation(libs.ktor.json); implementation(libs.ktor.server.websockets); implementation(libs.bouncycastle)
    implementation(libs.hikari); implementation(libs.postgresql); runtimeOnly(libs.logback)
    testImplementation(libs.junit)
}
// Les tests ont besoin d'un vrai PostgreSQL : TUNISOUM_TEST_DB=jdbc:postgresql://…
tasks.test { inputs.property("db", System.getenv("TUNISOUM_TEST_DB") ?: ""); testLogging { events("failed", "skipped") } }
