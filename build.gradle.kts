import org.gradle.kotlin.dsl.expand

plugins {
    java
}

group = "dev.lily"
version = "1.0.0"

repositories {
    mavenCentral()

    maven {
        name = "papermc"
        url = uri("https://repo.papermc.io/repository/maven-public/")
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.2.build.+")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.jar {
    archiveBaseName.set("LilsDeferred")
}

tasks.processResources {

    val properties = mapOf("version" to project.version)

    inputs.properties(properties)

    filesMatching("plugin.yml") {
        expand(properties)
    }
}