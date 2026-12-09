package org.octopusden.octopus.infrastructure.teamcity.client

import it.skrape.core.htmlDocument
import it.skrape.matchers.toBe
import it.skrape.selects.html5.textarea
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertIterableEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.octopusden.octopus.infrastructure.client.commons.ClientParametersProvider
import org.octopusden.octopus.infrastructure.client.commons.StandardBasicCredCredentialProvider
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityAddInvestigation
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityAddInvestigationBuildType
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityAddInvestigationBuildTypes
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityAgentRequirement
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityAssignee
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityAssignment
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityBuildTypes
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityCreateBuildType
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityCreateProject
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityCreateQueuedBuild
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityCreateVcsRoot
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityCreateVcsRootEntry
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityLinkBuildType
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityLinkFeature
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityLinkProject
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityLinkVcsRoot
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityProject
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityProperties
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityProperty
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityResolution
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityScope
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcitySnapshotDependency
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityStep
import org.octopusden.octopus.infrastructure.teamcity.client.dto.TeamcityTarget
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.AgentRequirementLocator
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.BuildLocator
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.BuildTypeLocator
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.ProjectLocator
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.PropertyLocator
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.TemplateLocator
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.VcsRootInstanceLocator
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.VcsRootLocator
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID

class TeamcityClassicClientTest {
    companion object {
        const val USER = "admin"
        const val PASSWORD = "admin"

        private val hostTeamcity2022 = System.getProperty("test.teamcity-2022-host")
            ?: throw Exception("System property 'test.teamcity-2022-host' must be defined")
        private val hostTeamcity2026 = System.getProperty("test.teamcity-2026-host")
            ?: throw Exception("System property 'test.teamcity-2026-host' must be defined")

        @JvmStatic
        fun teamcityConfigurations(): List<TeamcityTestConfiguration> =
            listOf(
                TeamcityTestConfiguration(
                    name = "v22",
                    host = hostTeamcity2022,
                    version = "2022.04.7 (build 109063)",
                ),
                TeamcityTestConfiguration(
                    name = "v26",
                    host = hostTeamcity2026,
                    version = "2026.3 (build 268273)",
                ),
            )

        @JvmStatic
        fun teamcityContexts(): List<TeamcityTestConfiguration> =
            teamcityConfigurations().map { TeamcityTestConfiguration(it.name, it.host, it.version) }
    }

    private fun createClient(config: TeamcityTestConfiguration): TeamcityClassicClient =
        TeamcityClassicClient(
            object : ClientParametersProvider {
                override fun getApiUrl() = "http://${config.host}"

                override fun getAuth() = StandardBasicCredCredentialProvider(USER, PASSWORD)
            },
        )

    private fun createProject(
        client: TeamcityClient,
        projectName: String,
        parentId: String = "RDDepartment",
    ) = client.createProject(
        TeamcityCreateProject(
            name = projectName,
            parentProject = TeamcityLinkProject(id = parentId),
        ),
    )

    /**
     * Creates a project, runs [block] against it, and guarantees the project is deleted
     * afterward (via `finally`) even if setup or assertions inside [block] throw.
     */
    private fun <T> withProject(
        client: TeamcityClient,
        projectName: String,
        parentId: String = "RDDepartment",
        block: (TeamcityProject) -> T,
    ): T {
        val project = createProject(client, projectName, parentId)
        try {
            return block(project)
        } finally {
            client.deleteProject(project.id)
        }
    }

    private fun createBuildType(
        client: TeamcityClient,
        buildName: String,
        projectId: String,
    ) = client.createBuildType(
        TeamcityCreateBuildType(
            name = buildName,
            project = TeamcityLinkProject(id = projectId),
        ),
    )

    private fun addInvestigation(
        client: TeamcityClient,
        buildTypeId: String,
        state: String,
        assigneeUsername: String,
        assigneeName: String,
        assigneeId: Long,
        resolutionType: String,
    ) = client.addInvestigation(
        TeamcityAddInvestigation(
            state = state,
            assignee = TeamcityAssignee(
                username = assigneeUsername,
                name = assigneeName,
                id = assigneeId,
            ),
            scope = TeamcityScope(
                buildTypes = TeamcityAddInvestigationBuildTypes(
                    listOf(
                        TeamcityAddInvestigationBuildType(
                            id = buildTypeId,
                        ),
                    ),
                ),
            ),
            target = TeamcityTarget(anyProblem = true),
            resolution = TeamcityResolution(
                type = resolutionType,
            ),
        ),
    )

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testServer(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        assertEquals(config.version, client.getServer().version)
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testProject(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestCreateProject") { project ->
            assertEquals(project, client.getProject(project.id))
            assertEquals(project, client.getProject(ProjectLocator(name = project.name)))
            val subProject = createProject(client, "SubProject", project.id)
            assertEquals(subProject.parentProjectId, project.id)
            assertEquals(subProject.parentProject?.name, project.name)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testProjectDescription(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestProjectDescription") { project ->
            val marker = "octopus-provisioning:v1 componentId=${UUID.randomUUID()} minorVersion=1.0 " +
                "parentProjectId=RDDepartment provisioningConfiguration={a=\"b\"} state=started"
            client.setProjectDescription(project.id, marker)
            assertEquals(marker, client.getProject(project.id).description)

            val updated = marker.replace("state=started", "state=complete")
            client.setProjectDescription(ProjectLocator(id = project.id), updated)
            assertEquals(updated, client.getProject(project.id).description)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testProjectWithoutDescription(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestProjectWithoutDescription") { project ->
            // The default getProject response carries no explicit fields spec; an unset description must be absent.
            assertNull(client.getProject(project.id).description)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testProjectLocatorByParameterEquals(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val uniqueSuffix = UUID.randomUUID().toString().replace("-", "_")
        val parameterName = "PARAM_EQUALS_TEST_$uniqueSuffix"
        withProject(client, "TestProjectLocatorParameterEquals_$uniqueSuffix") { project ->
            client.createParameter(ConfigurationType.PROJECT, project.id, parameterName, "expectedValue")
            val locator = ProjectLocator(
                parameter = listOf(
                    PropertyLocator(
                        name = parameterName,
                        value = "expectedValue",
                        matchType = PropertyLocator.MatchType.EQUALS,
                    ),
                ),
            )
            val projects = client.getProjectsWithLocatorAndFields(locator, "project(id,name,webUrl,href)").projects
            assertEquals(listOf(project.id), projects.map { it.id })
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun getBuildTypes(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        assertEquals(client.getBuildTypes(), TeamcityBuildTypes())
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun createBuildType(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestCreateBuildType") { project ->
            val buildType = createBuildType(client, "TestCreateBuildType", project.id)
            client.setBuildCounter(buildType.id, "21")
            assertEquals(buildType.name, "TestCreateBuildType")
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testBuildTypeFeature(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestBuildTypeFeature") { project ->
            val buildType = createBuildType(client, "TestBuildTypeFeature", project.id)
            client.addBuildTypeFeature(
                buildType.id,
                TeamcityLinkFeature(
                    type = "VcsLabeling",
                    id = "VcsLabeling",
                    properties = TeamcityProperties(
                        listOf(
                            TeamcityProperty("labelingPattern", "%LABELING_PATTERN%"),
                            TeamcityProperty("successfulOnly", "true"),
                            TeamcityProperty("vcsRootId", "vcsId"),
                        ),
                    ),
                ),
            )
            val features = client.getBuildTypeFeatures(buildType.id).features
            assertEquals(1, features.size)
            val feature = features.first()
            assertEquals("VcsLabeling", feature.type)
            val featureId = feature.id

            fun getVcsRootId() = client.getBuildTypeFeatureParameter(buildType.id, featureId, "vcsRootId")
            assertEquals("vcsId", getVcsRootId())
            client.updateBuildTypeFeatureParameter(buildType.id, featureId, "vcsRootId", "newVcsId")
            assertEquals("newVcsId", getVcsRootId())
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testSnapshotDependencies(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestSnapshotDependencies") { project ->
            val sourceBuildType = createBuildType(client, "SourceBuild", project.id)
            val buildType = createBuildType(client, "TestSnapshotDependencies", project.id)
            client.createSnapshotDependency(
                buildType.id,
                TeamcitySnapshotDependency(
                    id = sourceBuildType.name!!,
                    type = "snapshot_dependency",
                    properties = TeamcityProperties(
                        listOf(
                            TeamcityProperty("run-build-if-dependency-failed", "MAKE_FAILED_TO_START"),
                            TeamcityProperty("run-build-if-dependency-failed-to-start", "MAKE_FAILED_TO_START"),
                            TeamcityProperty("run-build-on-the-same-agent", "false"),
                            TeamcityProperty("take-started-build-with-same-revisions", "true"),
                            TeamcityProperty("take-successful-builds-only", "true"),
                        ),
                    ),
                    sourceBuildType = TeamcityLinkBuildType(sourceBuildType.id),
                ),
            )
            val dependency = client.getSnapshotDependencies(buildType.id).snapshotDependencies.first()
            client.deleteSnapshotDependency(buildType.id, dependency.id)
            assertNotEquals(sourceBuildType.name, dependency.id)
            assertEquals(sourceBuildType.id, dependency.id)
            assertEquals(sourceBuildType.id, dependency.sourceBuildType.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testBuildSteps(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestBuildSteps") { project ->
            val buildType = createBuildType(client, "TestBuildSteps", project.id)
            val step = TeamcityStep(
                id = "RUNNER_1",
                name = "cmd",
                type = "simpleRunner",
                disabled = false,
                properties = TeamcityProperties(
                    listOf(
                        TeamcityProperty("script.content", "echo 1"),
                        TeamcityProperty("teamcity.step.mode", "default"),
                        TeamcityProperty("use.custom.script", "true"),
                    ),
                ),
            )
            client.createBuildStep(
                buildType.id,
                step,
            )
            client.disableBuildStep(buildType.id, "RUNNER_1", true)
            val steps = client.getBuildSteps(buildType.id).steps
            assertEquals(true, steps.first().disabled)
            assertEquals(step.name, steps.first().name)
            // Local step with no template involved: TeamCity omits the attribute -> null.
            assertEquals(null, steps.first().inherited)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testInheritedBuildStep(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestInheritedBuildSteps") { project ->
            val template = client.createBuildType(
                TeamcityCreateBuildType(
                    name = "TestInheritedBuildStepsTemplate",
                    project = TeamcityLinkProject(id = project.id),
                    templateFlag = true,
                ),
            )
            val templateStep = TeamcityStep(
                id = "RUNNER_1",
                name = "cmd",
                type = "simpleRunner",
                disabled = false,
                properties = TeamcityProperties(
                    listOf(
                        TeamcityProperty("script.content", "echo 1"),
                        TeamcityProperty("teamcity.step.mode", "default"),
                        TeamcityProperty("use.custom.script", "true"),
                    ),
                ),
            )
            client.createBuildStep(template.id, templateStep)
            val buildType = createBuildType(client, "TestInheritedBuildSteps", project.id)
            client.attachTemplateToBuildType(buildType.id, template.id)
            val step = client.getBuildSteps(buildType.id).steps.first { it.name == templateStep.name }
            assertEquals(true, step.inherited)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testBuildVcsRoots(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestBuildVcsRoots") { project ->
            val buildType = createBuildType(client, "TestBuildVcsRoots", project.id)
            val url = "ssh://git@github.com:octopusden/octopus-external-systems-client.git"
            val vcsRoot = client.createVcsRoot(
                TeamcityCreateVcsRoot(
                    name = "${project.name}_VCS_ROOT",
                    vcsName = TeamcityVCSType.GIT.value,
                    projectLocator = project.id,
                    properties = TeamcityProperties(
                        listOf(
                            TeamcityProperty("url", url),
                            TeamcityProperty("branch", "master"),
                            TeamcityProperty("authMethod", "PRIVATE_KEY_DEFAULT"),
                            TeamcityProperty("userForTags", "tcagent"),
                            TeamcityProperty("username", "git"),
                            TeamcityProperty("ignoreKnownHosts", "true"),
                        ),
                    ),
                ),
            )
            client.createBuildTypeVcsRootEntry(
                buildType.id,
                TeamcityCreateVcsRootEntry(
                    id = vcsRoot.id,
                    vcsRoot = TeamcityLinkVcsRoot(vcsRoot.id),
                ),
            )
            val btVcsRootEntry = client.getBuildTypeVcsRootEntries(buildType.id).entries.first()
            val btVcsRoot = client.getBuildTypeVcsRootEntry(buildType.id, vcsRoot.id)
            val tcVcsRoot = client.getVcsRoot(vcsRoot.id)

            assertEquals(url, client.getVcsRootProperty(tcVcsRoot.id, "url"))
            val vcsRootsByLocator = client
                .getVcsRoots(
                    VcsRootLocator(
                        property = listOf(
                            PropertyLocator("url", url),
                        ),
                    ),
                ).vcsRoots
            assertEquals(1, vcsRootsByLocator.size)
            assertEquals(tcVcsRoot.id, vcsRootsByLocator.first().id)
            val newUrl = "ssh://git@github.com:octopusden/octopus-teamcity-automation.git"
            client.updateVcsRootProperty(tcVcsRoot.id, "url", newUrl)
            assertEquals(newUrl, client.getVcsRootProperty(tcVcsRoot.id, "url"))
            assertEquals("${project.name}_VCS_ROOT", tcVcsRoot.name)
            assertEquals(btVcsRootEntry.vcsRoot.href, btVcsRoot.vcsRoot.href)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testTemplates(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestTemplates") { project ->
            val buildType = createBuildType(client, "TestTemplates", project.id)
            val template = client.createBuildType(
                TeamcityCreateBuildType(
                    name = "Template",
                    project = TeamcityLinkProject(id = project.id),
                    templateFlag = true,
                ),
            )
            client.attachTemplateToBuildType(buildType.id, template.id)
            var modifiedBuildType = client.getBuildType(buildType.id)
            assertEquals(1, modifiedBuildType.templates!!.buildTypes.size)
            assertEquals(
                "Template",
                modifiedBuildType.templates!!
                    .buildTypes
                    .first()
                    .name,
            )
            client.detachTemplatesFromBuildType(buildType.id)
            modifiedBuildType = client.getBuildType(buildType.id)
            assertEquals(0, modifiedBuildType.templates!!.buildTypes.size)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testProjectBuildTypes(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestProjectBuildTypes") { project ->
            val buildType = client.createBuildType(project.id, "ProjectBuildType")
            assertEquals(
                buildType.name,
                client
                    .getBuildTypes(project.id)
                    .buildTypes
                    .first()
                    .name,
            )
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testBuildTypesAgentRequirements(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestProjectBuildTypes") { project ->
            val buildType = client.createBuildType(project.id, "ProjectBuildType")
            val properties = TeamcityProperties(
                listOf(
                    TeamcityProperty("property-name", "property-value"),
                ),
            )
            val requirement = client.addAgentRequirementToBuildType(
                BuildTypeLocator(id = buildType.id),
                TeamcityAgentRequirement(
                    id = null,
                    type = "matches",
                    properties = properties,
                    name = "requirementName",
                    disabled = false,
                    inherited = false,
                    href = "",
                ),
            )
            val actualResponse = client.getAgentRequirements(buildType.id)
            assertEquals(1, actualResponse.count)
            val actual = actualResponse.agentRequirements.first()
            assertEquals(requirement.id, actual.id)
            assertEquals("matches", actual.type)
            assertIterableEquals(properties.properties, actual.properties.properties)
            assertEquals(requirement, actual)
            client.deleteAgentRequirement(BuildTypeLocator(id = buildType.id), AgentRequirementLocator(id = requirement.id))
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testParameters(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestParameters") { project ->
            val buildType = createBuildType(client, "TestParameters", project.id)
            listOf(
                Pair(ConfigurationType.PROJECT, project.id),
                Pair(ConfigurationType.BUILD_TYPE, buildType.id),
            ).forEach { (type, id) ->
                client.createParameter(type, id, "empty_parameter")
                client.setParameter(type, id, "empty_parameter", "123")
                assertEquals("123", client.getParameter(type, id, "empty_parameter"))
                client.createParameter(type, id, "not_empty_parameter", "sun")
                assertEquals("sun", client.getParameter(type, id, "not_empty_parameter"))
                client.createParameter(type, id, TeamcityProperty("parameter", "someone"))
                assertEquals("someone", client.getParameter(type, id, "parameter"))
                client.setParameter(type, id, "parameter", "other")
                assertEquals("other", client.getParameter(type, id, "parameter"))
                client.deleteParameter(type, id, "parameter")
            }
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testProjectLocator(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        withProject(client, "TestProjectLocator") { project ->
            withProject(client, "AnotherTestProjectLocator") {
                client.createParameter(ConfigurationType.PROJECT, project.id, "ParameterName", "ParameterValue")
                val projects = client
                    .getProjects(
                        ProjectLocator(
                            count = 2000,
                            parameter = listOf(
                                PropertyLocator(
                                    name = "ParameterName",
                                    value = "ParameterValue",
                                ),
                            ),
                        ),
                    ).projects
                assertEquals(1, projects.size)
                assertEquals("TestProjectLocator", projects.first().name)
            }
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testUploadMetarunner(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val projectId = "RDDepartment"
        val metarunnerId = "TestMetarunner"
        val metarunnerName = "$metarunnerId.xml"
        val majorVer = config.version.substringBefore(".").toIntOrNull() ?: 0

        val testCreateContent = TeamcityClassicClientTest::class.java.classLoader
            .getResourceAsStream("${metarunnerId}Create.xml")!!
            .readBytes()
        client.uploadMetarunner(projectId, metarunnerName, testCreateContent)

        val testEditContent = TeamcityClassicClientTest::class.java.classLoader
            .getResourceAsStream("${metarunnerId}Edit.xml")!!
            .readBytes()
        client.uploadMetarunner(projectId, metarunnerName, testEditContent)

        // TC 2026 admin UI is a client-side SPA (uses URL fragments), so HTML scrape no
        // longer works. Verify via REST instead — the recipe must exist with the expected id.
        if (majorVer >= 2026) {
            val overview = client.getRecipeOverviewV2026(metarunnerId, projectId)
            assertEquals(metarunnerId, overview.id)
        } else {
            val (tabName, editQueryId, textAreaId) = when {
                majorVer >= 2025 -> Triple("recipe", "editRecipeId", "recipeContent")
                else -> Triple("metaRunner", "editRunnerId", "metaRunnerContent")
            }
            checkHtmlContent(
                "http://${config.host}/admin/editProject.html?projectId=$projectId&tab=$tabName&$editQueryId=$metarunnerId",
                textAreaId,
                String(testEditContent),
            )
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testQueueBuild(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestQueueBuild")
        try {
            val buildType = createBuildType(client, "TestQueueBuildType", project.id)
            val request = TeamcityCreateQueuedBuild(
                buildType = BuildTypeLocator(id = buildType.id),
                branchName = "master",
            )
            val queued = client.queueBuild(request)
            assertNotNull(queued.id)
            assertEquals("queued", queued.state)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetBuildAndGetBuildWithFields(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestGetBuild")
        try {
            val buildType = createBuildType(client, "TestGetBuildType", project.id)
            val queued = client.queueBuild(
                TeamcityCreateQueuedBuild(
                    buildType = BuildTypeLocator(id = buildType.id),
                    branchName = "master",
                ),
            )
            val buildId = queued.id

            val build = client.getBuild(buildId)
            assertEquals(buildId, build.id)
            assertEquals(buildType.id, build.buildTypeId)

            val fields = "id,buildTypeId,buildType(id,name),number,status,state," +
                "branchName,defaultBranch,href,webUrl,finishDate"
            val withFields = client.getBuildWithFields(buildId, fields)
            assertEquals(buildId, withFields.id)
            assertEquals(buildType.id, withFields.buildTypeId)
            assertNotNull(withFields.buildType)
            assertEquals(buildType.id, withFields.buildType!!.id)
            assertNotNull(withFields.state)
            assertEquals("master", withFields.branchName)
            assertNotNull(withFields.defaultBranch)
            assertNotNull(withFields.href)
            assertNotNull(withFields.webUrl)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetBuildWithFieldsRespectsFieldSelector(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestGetBuildFieldSelector")
        try {
            val buildType = createBuildType(client, "TestGetBuildFieldSelectorType", project.id)
            val queued = client.queueBuild(
                TeamcityCreateQueuedBuild(
                    buildType = BuildTypeLocator(id = buildType.id),
                    branchName = "master",
                ),
            )
            val buildId = queued.id

            val minimal = client.getBuildWithFields(buildId, "id,state")
            assertEquals(buildId, minimal.id)
            assertNotNull(minimal.state)
            assertNull(minimal.buildTypeId)
            assertNull(minimal.buildType)
            assertNull(minimal.number)
            assertNull(minimal.branchName)
            assertNull(minimal.defaultBranch)
            assertNull(minimal.href)
            assertNull(minimal.webUrl)
            assertNull(minimal.finishDate)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetAllBuildsWithLocatorAndFieldsWalksPastTheFirstPage(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestGetAllBuildsWithLocatorAndFieldsPaging")
        try {
            val buildType = createBuildType(client, "TestGetAllBuildsWithLocatorAndFieldsPagingType", project.id)
            val queuedIds = (1..5)
                .map {
                    client
                        .queueBuild(
                            TeamcityCreateQueuedBuild(
                                buildType = BuildTypeLocator(id = buildType.id),
                                branchName = "master",
                            ),
                        ).id
                }.toSet()

            val builds = client.getAllBuildsWithLocatorAndFields(
                BuildLocator(buildType = BuildTypeLocator(id = buildType.id), state = "queued"),
                "build(id)",
                pageSize = 2,
            )

            assertEquals(queuedIds, builds.map { it.id }.toSet())
        } finally {
            client.deleteProject(project.id)
        }
    }

    private fun awaitVcsBranch(
        client: TeamcityClient,
        buildTypeId: String,
    ): String {
        val fields = "buildType(id,branches(\$locator(policy:ALL_BRANCHES),branch(name)))"
        repeat(20) {
            val buildType = client
                .getBuildTypesWithLocatorAndFields(BuildTypeLocator(id = buildTypeId), fields)
                .buildTypes
                .first()
            val branch = buildType.branches?.branches?.firstOrNull { it.name != "<default>" }
            if (branch != null) return branch.name!!
            Thread.sleep(3000)
        }
        error("VCS branch was not detected for build type $buildTypeId in time")
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetAllBuildTypesWithLocatorAndFieldsReturnsLatestBuildPerBranch(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestBuildTypesLatestPerBranch")
        try {
            val template = client.createBuildType(
                TeamcityCreateBuildType(
                    name = "Template",
                    project = TeamcityLinkProject(id = project.id),
                    templateFlag = true,
                ),
            )
            val withVcs = createBuildType(client, "WithVcs", project.id)
            client.attachTemplateToBuildType(withVcs.id, template.id)
            val withoutVcs = createBuildType(client, "WithoutVcs", project.id)
            client.attachTemplateToBuildType(withoutVcs.id, template.id)
            createBuildType(client, "Unrelated", project.id)

            val vcsRoot = client.createVcsRoot(
                TeamcityCreateVcsRoot(
                    name = "${project.name}_VCS_ROOT",
                    vcsName = TeamcityVCSType.GIT.value,
                    projectLocator = project.id,
                    properties = TeamcityProperties(
                        listOf(
                            TeamcityProperty("url", "https://github.com/octocat/Hello-World.git"),
                            TeamcityProperty("branch", "refs/heads/master"),
                            TeamcityProperty("authMethod", "ANONYMOUS"),
                        ),
                    ),
                ),
            )
            client.createBuildTypeVcsRootEntry(
                withVcs.id,
                TeamcityCreateVcsRootEntry(id = vcsRoot.id, vcsRoot = TeamcityLinkVcsRoot(vcsRoot.id)),
            )

            val branchName = awaitVcsBranch(client, withVcs.id)
            val queued = client.queueBuild(
                TeamcityCreateQueuedBuild(buildType = BuildTypeLocator(id = withVcs.id), branchName = branchName),
            )

            val fields = "buildType(id,name,branches(\$locator(policy:ALL_BRANCHES)," +
                "branch(name,builds(\$locator(count:1,state:queued),build(id,status,branchName)))))"

            // pageSize:1 with 2 matching build-types forces getAllBuildTypesWithLocatorAndFields to
            // follow nextHref, proving it doesn't stop at the first page.
            val buildTypes = client.getAllBuildTypesWithLocatorAndFields(
                BuildTypeLocator(template = TemplateLocator(id = template.id)),
                fields,
                pageSize = 1,
            )

            assertEquals(setOf(withVcs.id, withoutVcs.id), buildTypes.map { it.id }.toSet())

            val withVcsResult = buildTypes.single { it.id == withVcs.id }
            val branch = withVcsResult.branches!!.branches.single { it.name == branchName }
            assertEquals(
                queued.id,
                branch.builds!!
                    .builds
                    .single()
                    .id,
            )
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetAllBuildsWithLocatorAndFieldsSurvivesALowLookupLimit(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestLowLookupLimit")
        try {
            val buildType = createBuildType(client, "TestLowLookupLimitType", project.id)
            val queuedIds = (1..3)
                .map {
                    client
                        .queueBuild(
                            TeamcityCreateQueuedBuild(
                                buildType = BuildTypeLocator(id = buildType.id),
                                branchName = "master",
                            ),
                        ).id
                }.toSet()

            // lookupLimit = 1 forces TeamCity to stop scanning after a single entity per request,
            // so the fix must be proven by nextHref alone - count is high enough that count-based
            // pagination would never kick in on its own.
            val builds = client.getAllBuildsWithLocatorAndFields(
                BuildLocator(buildType = BuildTypeLocator(id = buildType.id), state = "queued", lookupLimit = 1),
                "build(id)",
                pageSize = 100,
            )

            assertEquals(queuedIds, builds.map { it.id }.toSet())
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetProjectsWithLocatorAndFields(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "testGetProjectsWithFields")
        try {
            val subProject = createProject(client, "SubProject_WithFields", project.id)
            val buildType = createBuildType(client, "testGetProjectsWithFieldsBuildType", project.id)
            val fields = "project(id,name,webUrl,archived,href," +
                "buildTypes(buildType(id,name,projectId,projectName,href,template,vcs-root-entries))," +
                "projects(project(id,name,webUrl,archived,href)))"
            val locator = ProjectLocator(name = project.name)
            val actualProject = client.getProjectsWithLocatorAndFields(locator, fields).projects.first()
            val expectedProject = client.getProject(project.id)

            assertEquals(expectedProject.id, actualProject.id)
            assertEquals(expectedProject.name, actualProject.name)

            val actualBuildTypes = actualProject.buildTypes
            assertNotNull(actualBuildTypes)
            assertEquals(expectedProject.buildTypes!!.buildTypes.size, actualBuildTypes!!.buildTypes.size)
            assertEquals(buildType.id, actualBuildTypes.buildTypes.first().id)

            val actualInnerProjects = actualProject.projects
            assertNotNull(actualInnerProjects)
            assertEquals(expectedProject.projects!!.projects.size, actualInnerProjects!!.projects.size)
            assertEquals(subProject.id, actualInnerProjects.projects.first().id)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetProjectsByParameterNameOnlyExposesParameters(config: TeamcityTestConfiguration) {
        // Verifies the batch-lookup pattern:
        //   GET /projects?locator=parameter:(name:X)&fields=project(...,parameters(property(name,value)))
        // The locator filters projects by parameter NAME only (no value); the fields spec asks
        // TC to include parameter name/value pairs in the response so callers can group by value
        // client-side. Two pieces under test:
        //   1. PropertyLocator(name = ...) — name-only, no value (requires PropertyLocator.value to be nullable).
        //   2. TeamcityProject.parameters — parameter map deserialised from the response.
        val uniqueSuffix = UUID.randomUUID().toString().replace("-", "_")
        val uniqueParamName = "PARAM_NAME_ONLY_TEST_$uniqueSuffix"
        val client = createClient(config)
        val project = createProject(client, "testGetProjectsByParameterNameOnly_$uniqueSuffix")
        try {
            client.createParameter(ConfigurationType.PROJECT, project.id, uniqueParamName, "expectedValue")
            val locator = ProjectLocator(parameter = listOf(PropertyLocator(name = uniqueParamName)))
            // `href` is included intentionally — `TeamcityProject.href` is non-nullable, so
            // deserialisation throws if the fields spec omits it (TC then returns no `href`
            // and Jackson sees a missing required field). Same constraint applies to `webUrl`,
            // which is already in the spec because the test asserts on it indirectly via project
            // identity.
            val fields = "project(id,name,webUrl,href,parameters(property(name,value)))"
            val response = client.getProjectsWithLocatorAndFields(locator, fields)

            assertEquals(1, response.projects.size)
            val actualProject = response.projects.single()
            assertEquals(project.id, actualProject.id)

            val parameters = actualProject.parameters
            assertNotNull(parameters)
            val matched = parameters!!.properties.firstOrNull { it.name == uniqueParamName }
            assertNotNull(matched)
            assertEquals("expectedValue", matched!!.value)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetBuildTypesWithVcsRootInstanceLocatorAndFields(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestGetBuildTypesWithVcsRootInstanceLocatorAndFields")
        try {
            val buildType =
                createBuildType(client, "TestGetBuildTypesWithVcsRootInstanceLocatorAndFieldsBuildType", project.id)
            val url = "ssh://git@github.com:octopusden/octopus-external-systems-client.git"
            val vcsRoot = client.createVcsRoot(
                TeamcityCreateVcsRoot(
                    name = "${project.name}_VCS_ROOT",
                    vcsName = TeamcityVCSType.GIT.value,
                    projectLocator = project.id,
                    properties = TeamcityProperties(
                        listOf(
                            TeamcityProperty("url", url),
                            TeamcityProperty("branch", "master"),
                            TeamcityProperty("authMethod", "PRIVATE_KEY_DEFAULT"),
                            TeamcityProperty("userForTags", "tcagent"),
                            TeamcityProperty("username", "git"),
                            TeamcityProperty("ignoreKnownHosts", "true"),
                        ),
                    ),
                ),
            )
            client.createBuildTypeVcsRootEntry(
                buildType.id,
                TeamcityCreateVcsRootEntry(
                    id = vcsRoot.id,
                    vcsRoot = TeamcityLinkVcsRoot(vcsRoot.id),
                ),
            )
            val locator = VcsRootInstanceLocator(
                property = listOf(PropertyLocator("url", url, PropertyLocator.MatchType.EQUALS, ignoreCase = true)),
                count = 2000,
            )
            val fields = "buildType(id,name,projectId,projectName,href)"
            val result = client.getBuildTypesWithVcsRootInstanceLocatorAndFields(locator, fields)
            val found = result.buildTypes
            assertNotNull(found)
            assertEquals(1, found.size)
            val actual = found.first()
            assertEquals(buildType.id, actual.id)
            assertEquals(buildType.name, actual.name)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetVcsRootInstances(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestGetVcsRootInstances")
        try {
            val buildType = createBuildType(client, "TestGetVcsRootInstancesBuildType", project.id)
            val url = "ssh://git@github.com:octopusden/octopus-external-systems-client.git"
            val vcsRoot = client.createVcsRoot(
                TeamcityCreateVcsRoot(
                    name = "${project.name}_VCS_ROOT",
                    vcsName = TeamcityVCSType.GIT.value,
                    projectLocator = project.id,
                    properties = TeamcityProperties(
                        listOf(
                            TeamcityProperty("url", url),
                            TeamcityProperty("branch", "master"),
                            TeamcityProperty("authMethod", "PRIVATE_KEY_DEFAULT"),
                            TeamcityProperty("userForTags", "tcagent"),
                            TeamcityProperty("username", "git"),
                            TeamcityProperty("ignoreKnownHosts", "true"),
                        ),
                    ),
                ),
            )
            client.createBuildTypeVcsRootEntry(
                buildTypeId = buildType.id,
                vcsRootEntry = TeamcityCreateVcsRootEntry(
                    id = vcsRoot.id,
                    vcsRoot = TeamcityLinkVcsRoot(vcsRoot.id),
                ),
            )
            val locator = VcsRootInstanceLocator(
                property = listOf(
                    PropertyLocator(
                        "url",
                        url,
                        PropertyLocator.MatchType.EQUALS,
                        ignoreCase = true,
                    ),
                ),
            )
            val instances = client.getVcsRootInstances(locator).vcsRootInstances
            assertEquals(vcsRoot.id, instances.first().vcsRootId)

            val instanceId = instances.first().id
            val single = client.getVcsRootInstance(instanceId)
            assertEquals(instanceId, single.id)
            assertEquals(vcsRoot.id, single.vcsRootId)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testAddInvestigation(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestInvestigation")
        val buildType = createBuildType(client, "TestInvestigation", project.id)
        try {
            val investigation = addInvestigation(client, buildType.id, "TAKEN", "admin", "admin", 1, "whenFixed")

            assertEquals("admin", investigation.assignee?.username)
            assertEquals("TAKEN", investigation.state)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetInvestigation(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestGetInvestigation")
        val buildType = createBuildType(client, "TestGetInvestigation", project.id)
        try {
            addInvestigation(client, buildType.id, "TAKEN", "admin", "admin", 1, "whenFixed")

            val investigations = client.getInvestigationWithInvestigationLocator(buildType.id)

            assertEquals(1, investigations.investigation.size)
            assertEquals(
                "admin",
                investigations.investigation
                    .get(0)
                    ?.assignee
                    ?.username,
            )
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testGetEmptyInvestigation(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestNullInvestigation")
        val buildType = createBuildType(client, "TestNullInvestigation", project.id)
        try {
            val investigations = client.getInvestigationWithInvestigationLocator(buildType.id)
            assertEquals(0, investigations.investigation.size)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testUpdateInvestigationComment(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val project = createProject(client, "TestUpdateInvestigationComment")
        val buildType = createBuildType(client, "TestUpdateInvestigationComment", project.id)
        try {
            addInvestigation(client, buildType.id, "TAKEN", "admin", "admin", 1, "whenFixed")
            val comment = "Updated investigation comment"
            client.addInvestigation(
                TeamcityAddInvestigation(
                    state = "TAKEN",
                    assignee = TeamcityAssignee(username = "admin", name = "admin", id = 1),
                    assignment = TeamcityAssignment(text = comment),
                    scope = TeamcityScope(
                        buildTypes = TeamcityAddInvestigationBuildTypes(
                            listOf(TeamcityAddInvestigationBuildType(id = buildType.id)),
                        ),
                    ),
                    target = TeamcityTarget(anyProblem = true),
                    resolution = TeamcityResolution(type = "whenFixed"),
                ),
            )
            val investigations = client.getInvestigationWithInvestigationLocator(buildType.id)
            assertEquals(1, investigations.investigation.size)
            assertEquals(comment, investigations.investigation[0].assignment?.text)
        } finally {
            client.deleteProject(project.id)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testAssignProjectRoleToUser(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val suffix = UUID.randomUUID().toString().substring(0, 8)
        val username = "testRoleUser_$suffix"
        val password = UUID.randomUUID().toString()
        createTestUser(config.host, username, password)
        try {
            val projectRole = client.assignProjectRoleToUser(
                username,
                TeamcityRole.PROJECT_ADMIN,
                "RDDepartment",
            )
            assertEquals("PROJECT_ADMIN", projectRole.roleId)
            assertEquals("RDDepartment", projectRole.scope?.project)
        } finally {
            deleteTestUser(config.host, username)
        }
    }

    @ParameterizedTest
    @MethodSource("teamcityContexts")
    fun testAssignGlobalRoleToUser(config: TeamcityTestConfiguration) {
        val client = createClient(config)
        val suffix = UUID.randomUUID().toString().substring(0, 8)
        val username = "testGlobalRoleUser_$suffix"
        val password = UUID.randomUUID().toString()
        createTestUser(config.host, username, password)
        try {
            val globalRole = client.assignGlobalRoleToUser(
                username,
                TeamcityRole.SYSTEM_ADMIN,
            )
            assertEquals("SYSTEM_ADMIN", globalRole.roleId)
        } finally {
            deleteTestUser(config.host, username)
        }
    }

    private fun createTestUser(
        host: String,
        username: String,
        password: String,
    ) {
        val response = HttpClient.newHttpClient().send(
            HttpRequest
                .newBuilder()
                .uri(URI("http://$host/app/rest/users"))
                .header("Authorization", "Basic YWRtaW46YWRtaW4=")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""{"username":"$username","password":"$password"}"""))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        check(response.statusCode() in 200..299) {
            "Failed to create test user '$username': HTTP ${response.statusCode()} ${response.body()}"
        }
    }

    private fun deleteTestUser(
        host: String,
        username: String,
    ) {
        val response = HttpClient.newHttpClient().send(
            HttpRequest
                .newBuilder()
                .uri(URI("http://$host/app/rest/users/username:$username"))
                .header("Authorization", "Basic YWRtaW46YWRtaW4=")
                .DELETE()
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        check(response.statusCode() in 200..299) {
            "Failed to delete test user '$username': HTTP ${response.statusCode()} ${response.body()}"
        }
    }

    private fun checkHtmlContent(
        url: String,
        textareaId: String,
        expectedContent: String,
    ) {
        val responseBody = HttpClient
            .newHttpClient()
            .send(
                HttpRequest
                    .newBuilder()
                    .uri(URI(url))
                    .header("Authorization", "Basic YWRtaW46YWRtaW4=")
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            ).body()

        htmlDocument(responseBody) {
            textarea {
                withId = textareaId
                findAll {
                    size toBe 1
                    this[0].text toBe expectedContent
                }
            }
        }
    }
}
