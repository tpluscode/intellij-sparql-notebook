plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.github.tpluscode"
version = "0.1.0"

val localIdePath = providers.gradleProperty("localIdePath").orNull

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        if (localIdePath == null) {
            intellijIdea("2026.3.0.1")
        } else {
            local(localIdePath)
        }
    }

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.3")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.18.2")
    implementation("org.apache.jena:jena-arq:6.3.0") {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.3")
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

tasks.test {
    useJUnitPlatform()
}

intellijPlatform {
    buildSearchableOptions = false

    pluginConfiguration {
        ideaVersion {
            sinceBuild = "263"
        }
    }
}
