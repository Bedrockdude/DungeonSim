import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    id("net.fabricmc.fabric-loom") version "1.18.4"
}

version = property("mod_version") as String
group = property("maven_group") as String

base {
    archivesName.set("dungeonsim")
}

repositories {
    mavenCentral()
}

loom {
    mods {
        register("dungeonsim") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    implementation("net.fabricmc:fabric-language-kotlin:${property("fabric_kotlin_version")}")
}

// Room/door data from the DungeonData repo is bundled into the jar.
val copyDungeonData by tasks.registering(Copy::class) {
    from("Examples/DungeonData-main") {
        include("room_data/**", "door_data/**", "dungeon_layouts.txt")
    }
    into(layout.buildDirectory.dir("generated/dungeondata/data/dungeonsim/dungeondata"))
}

sourceSets.main {
    resources.srcDir(layout.buildDirectory.dir("generated/dungeondata"))
}

tasks.processResources {
    dependsOn(copyDungeonData)
    val version = project.version
    inputs.property("version", version)
    filesMatching("fabric.mod.json") {
        expand("version" to version)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
    }
}

loom {
    runs {
        named("client") {
            // gradlew runClient -Pbench="<saved layout>": plays that layout unattended in run-bench, for a mod
            // under test (cgc) to run. Its results go to run-bench/cgc-bench.
            (project.findProperty("bench") as String?)?.let { layout ->
                runDir("run-bench")
                vmArg("-Ddungeonsim.bench.layout=$layout")
                vmArg("-Dcgc.bench=true")
                (project.findProperty("benchRepeat") as String?)?.let {
                    vmArg("-Ddungeonsim.bench.repeat=$it")
                    vmArg("-Dcgc.bench.repeat=$it")
                }
            }
            // gradlew runClient -PstudioBatch=<room or "first">: opens the Route Studio there and has cgc generate every
            // studio room's door routes (into run-bench/config/cgc/doorroutes), then closes.
            (project.findProperty("studioBatch") as String?)?.let { room ->
                runDir("run-bench")
                vmArg("-Ddungeonsim.studio=$room")
                vmArg("-Dcgc.routes.batch=true")
                (project.findProperty("studioForce") as String?)?.let { vmArg("-Dcgc.routes.batch.force=true") }
            }
            if (project.hasProperty("autotest")) {
                vmArg("-Ddungeonsim.autotest=true")
                runDir("run-test")
                (project.findProperty("autotestCmd") as String?)?.let { vmArg("-Ddungeonsim.autotest.cmd=$it") }
                // -PautotestBoss=p5 (or p5:dragons): the unattended run goes into that boss phase instead of a dungeon.
                (project.findProperty("autotestBoss") as String?)?.let { vmArg("-Ddungeonsim.autotest.boss=$it") }
            }
        }
    }
}
