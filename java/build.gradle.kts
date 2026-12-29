plugins {
    java
    alias(libs.plugins.spring.boot)
}

group = "cherry.fsa"
version = "0.0.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(libs.picocli)
    implementation(libs.javaparser.core)
    implementation(libs.javaparser.symbol.solver)
    implementation(libs.jackson.core)
    implementation(libs.snakeyaml.engine)
    constraints {
        implementation(libs.guava) {
            because("symbol solver が求める版の脆弱性 GHSA-xxph-c9ww-hj94 への対策")
        }
    }

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.archunit)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 25
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial,-classfile", "-Werror"))
}

tasks.processResources {
    val toolVersion = project.version.toString()
    inputs.property("version", toolVersion)
    filesMatching("fsa-version.properties") {
        expand("version" to toolVersion)
    }
}

springBoot {
    mainClass = "cherry.fsa.cli.Main"
}

// 名前は TypeScript 版の fsa.mjs にそろえる。版は fsa --version で分かる
tasks.bootJar {
    archiveFileName = "fsa.jar"
    includeTools = false
    from(rootProject.file("../LICENSE")) {
        into("META-INF")
    }
}

// 配布するのは実行可能 JAR だけにする
tasks.jar {
    enabled = false
}

// samples/self-analysis の設定で使う依存 JAR
tasks.register<Sync>("selfAnalysisClasspath") {
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("self-analysis-cp"))
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "2g"
    inputs.dir("../testdata")
}
