plugins {
    kotlin("jvm")
    application
}

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("biz.northeye.carreplotter.roads.MainKt")
    applicationDefaultJvmArgs = listOf("-Xmx6g")
}

tasks.test {
    useJUnitPlatform()
}
