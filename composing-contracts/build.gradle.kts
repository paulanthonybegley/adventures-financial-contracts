plugins {
    kotlin("jvm") version "1.9.20"
    application
}

repositories {
    mavenCentral()
}

application {
    mainClass.set("com.example.contracts.MainKt")
}

tasks.test {
    useJUnitPlatform()
}
