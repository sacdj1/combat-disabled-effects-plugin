plugins {
    `java-library`
}

group = "dev.sacdj.scde"
version = "0.1.0"

java {
    toolchain {
        // this is the COMPILE target, resolved via Gradle's own toolchain
        // auto-detection - it does not need to match whatever JDK is
        // running the Gradle daemon itself (that's controlled separately,
        // e.g. via JAVA_HOME/org.gradle.java.home, and Gradle 8.11 doesn't
        // reliably run its own daemon on a JDK this new yet).
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // compileOnly, not implementation - the actual Paper API classes are
    // provided by the server jar at runtime; bundling them into our plugin
    // jar would just bloat it and risk classloader conflicts.
    compileOnly("io.papermc.paper:paper-api:26.2.build.60-beta")
    // SCDCC (Combat Disable/Cooldown Core) - optional shared component, see
    // combat-disable-core-plugin. compileOnly + never bundled/shaded: at
    // runtime this plugin looks the API up via Bukkit's ServicesManager
    // (null-safe) rather than a hard classpath dependency, so it still
    // works completely standalone if SCDCC isn't installed. Manual,
    // build-order-dependent local jar reference (not a real published
    // artifact yet) - build combat-disable-core-plugin first.
    compileOnly(files("../combat-disable-core-plugin/build/libs/combat-disable-core-plugin-0.1.0.jar"))
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.processResources {
    val props = mapOf("version" to version)
    inputs.properties(props)
    filesMatching("plugin.yml") {
        expand(props)
    }
}
