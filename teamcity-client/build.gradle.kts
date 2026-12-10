import com.avast.gradle.dockercompose.ComposeExtension

plugins {
    id("com.avast.gradle.docker-compose")
    id("org.octopusden.octopus.oc-template")
}

java {
    withJavadocJar()
    withSourcesJar()
}

repositories {
    mavenCentral()
}

java.targetCompatibility = JavaVersion.VERSION_1_8

dependencies {
    api(project(":client-commons"))
    api("io.github.openfeign.form:feign-form:3.8.0")
    testImplementation("org.slf4j:slf4j-simple:2.0.7")
    testImplementation("junit:junit:4.13.1")
    testImplementation("org.junit.jupiter:junit-jupiter:5.8.1")
    testImplementation("it.skrape:skrapeit:1.2.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

configure<ComposeExtension> {
    useComposeFiles.add(
        layout.projectDirectory
            .file("docker/docker-compose.yml")
            .asFile.path,
    )
    waitForTcpPorts.set(true)
    // The standalone docker-compose binary, as plugin 0.16 used; 0.17 defaults to `docker compose`.
    useDockerComposeV2.set(false)
    captureContainersOutputToFiles.set(layout.buildDirectory.dir("docker-logs"))
    environment.putAll(
        mapOf(
            "DOCKER_REGISTRY" to project.property("docker.registry") as String,
            "TEAMCITY_2022_IMAGE_TAG" to project.property("teamcity-2022.image-tag") as String,
            "TEAMCITY_2026_IMAGE_TAG" to project.property("teamcity-2026.image-tag") as String,
        ),
    )
}

fun String.getExt() = project.ext[this] as String

val commonOkdParameters = mapOf(
    "ACTIVE_DEADLINE_SECONDS" to "okdActiveDeadlineSeconds".getExt(),
    "DOCKER_REGISTRY" to "dockerRegistry".getExt(),
    "SERVICE_ACCOUNT_ANYUID" to project.properties["okd.service-account-anyuid"] as String,
)

ocTemplate {
    workDir.set(layout.buildDirectory.dir("okd"))
    clusterDomain.set("okdClusterDomain".getExt())
    namespace.set("okdProject".getExt())
    prefix.set("ext-clients")

    "okdWebConsoleUrl".getExt().takeIf { it.isNotBlank() }?.let {
        webConsoleUrl.set(it)
    }

    group("teamcityPVCs").apply {
        service("teamcity22-pvc") {
            templateFile.set(rootProject.layout.projectDirectory.file("okd/teamcity-pvc.yaml"))
            parameters.set(
                mapOf(
                    "TEAMCITY_ID" to "22",
                ),
            )
        }
        service("teamcity26-pvc") {
            templateFile.set(rootProject.layout.projectDirectory.file("okd/teamcity-pvc.yaml"))
            parameters.set(
                mapOf(
                    "TEAMCITY_ID" to "26",
                ),
            )
        }
    }

    group("teamcitySeedUploaders").apply {
        service("teamcity22-uploader") {
            templateFile.set(rootProject.layout.projectDirectory.file("okd/teamcity-uploader.yaml"))
            parameters.set(
                commonOkdParameters + mapOf(
                    "TEAMCITY_ID" to "22",
                ),
            )
        }
        service("teamcity26-uploader") {
            templateFile.set(rootProject.layout.projectDirectory.file("okd/teamcity-uploader.yaml"))
            parameters.set(
                commonOkdParameters + mapOf(
                    "TEAMCITY_ID" to "26",
                ),
            )
        }
    }

    group("teamcityServers").apply {
        service("teamcity22") {
            templateFile.set(rootProject.layout.projectDirectory.file("okd/teamcity.yaml"))
            parameters.set(
                commonOkdParameters + mapOf(
                    "TEAMCITY_IMAGE_TAG" to properties["teamcity-2022.image-tag"] as String,
                    "TEAMCITY_ID" to "22",
                    // Requests kept low, limits unchanged: on the shared test-env namespace's
                    // 6-core nodes a half-core request per pod is too much to schedule, and both
                    // TeamCity pods then sit in Pending until the readiness check gives up. Same
                    // fix as octopus-teamcity-automation #67; the limit still allows the burst
                    // these servers need while starting.
                    "CPU_REQUEST" to "50m",
                    "CPU_LIMIT" to "2000m",
                    "MEMORY_REQUEST" to "1.5Gi",
                    "MEMORY_LIMIT" to "2Gi",
                ),
            )
        }
        service("teamcity26") {
            templateFile.set(rootProject.layout.projectDirectory.file("okd/teamcity.yaml"))
            parameters.set(
                commonOkdParameters + mapOf(
                    "TEAMCITY_IMAGE_TAG" to project.properties["teamcity-2026.image-tag"] as String,
                    "TEAMCITY_ID" to "26",
                    "CPU_REQUEST" to "50m",
                    "CPU_LIMIT" to "2000m",
                    "MEMORY_REQUEST" to "1.5Gi",
                    "MEMORY_LIMIT" to "3.5Gi",
                ),
            )
        }
    }
}

val copyFilesTeamcity2022 = tasks.register<Exec>("copyFilesTeamcity2022") {
    dependsOn("ocCreateTeamcityPVCs", "ocCreateTeamcitySeedUploaders")
    val localFile = layout.projectDirectory
        .dir("docker/data.zip")
        .asFile.absolutePath
    commandLine(
        "oc",
        "cp",
        localFile,
        "-n",
        "okdProject".getExt(),
        "${ocTemplate.getPod("teamcity22-uploader")}:/seed/seed.zip",
    )
}

val copyFilesTeamcity2026 = tasks.register<Exec>("copyFilesTeamcity2026") {
    dependsOn("ocCreateTeamcityPVCs", "ocCreateTeamcitySeedUploaders")
    val localFile = layout.projectDirectory
        .dir("docker/dataV26.zip")
        .asFile.absolutePath
    commandLine(
        "oc",
        "cp",
        localFile,
        "-n",
        "okdProject".getExt(),
        "${ocTemplate.getPod("teamcity26-uploader")}:/seed/seed.zip",
    )
}

val seedTeamcity = tasks.register("seedTeamcity") {
    dependsOn(copyFilesTeamcity2022, copyFilesTeamcity2026)
    finalizedBy("ocLogsTeamcitySeedUploaders", "ocDeleteTeamcitySeedUploaders")
}

tasks.named("ocCreateTeamcityServers").configure {
    dependsOn(seedTeamcity)
}

tasks.withType<Test> {
    // Only the server-backed `test` task needs the TeamCity instances; `unitTest` below stays out of
    // this wiring so it can run where docker-compose is unavailable (GitHub-hosted runners).
    if (name != "test") return@withType
    when ("testPlatform".getExt()) {
        "okd" -> {
            systemProperties["test.teamcity-2022-host"] = ocTemplate.getOkdHost("teamcity22")
            systemProperties["test.teamcity-2026-host"] = ocTemplate.getOkdHost("teamcity26")
            dependsOn("ocCreateTeamcityServers")
            finalizedBy("ocLogsTeamcityServers", "ocDeleteTeamcityServers", "ocDeleteTeamcityPVCs")
        }
        "docker" -> {
            systemProperties["test.teamcity-2022-host"] = "localhost:8111"
            systemProperties["test.teamcity-2026-host"] = "localhost:8112"
            dockerCompose.isRequiredBy(this)
        }
    }
}

tasks.named("composeUp") {
    dependsOn(prepareTeamcity2022Data)
    dependsOn(prepareTeamcity2026Data)
}

val prepareTeamcity2022Data = tasks.register<Sync>("prepareTeamcity2022Data") {
    from(zipTree(layout.projectDirectory.file("docker/data.zip")))
    into(layout.buildDirectory.dir("teamcity-server-2022"))
}

val prepareTeamcity2026Data = tasks.register<Sync>("prepareTeamcity2026Data") {
    from(zipTree(layout.projectDirectory.file("docker/dataV26.zip")))
    into(layout.buildDirectory.dir("teamcity-server-2026"))
}

// Docker-free subset of the suite, so the quality job can measure coverage without docker-compose.
// Explicit include list rather than an exclude: a new server-backed test must not silently start
// running here.
tasks.register<Test>("unitTest") {
    group = "verification"
    val testSourceSet = sourceSets["test"]
    testClassesDirs = testSourceSet.output.classesDirs
    classpath = testSourceSet.runtimeClasspath
    filter {
        includeTestsMatching("*LocatorTest")
        includeTestsMatching("*ProjectDescriptionWireTest")
        includeTestsMatching("*ConstructionTest")
    }
}
