plugins { kotlin("jvm") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
/** PC 젠과 맞춰 보는 시험용 명령줄 도구. 앱에는 들어가지 않아요. */
tasks.register<JavaExec>("cli") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.timmnery.enso.core.CliKt")
}
