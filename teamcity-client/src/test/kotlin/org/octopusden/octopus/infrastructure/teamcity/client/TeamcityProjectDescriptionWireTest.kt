package org.octopusden.octopus.infrastructure.teamcity.client

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.octopusden.octopus.infrastructure.client.commons.ClientParametersProvider
import org.octopusden.octopus.infrastructure.client.commons.StandardBasicCredCredentialProvider
import org.octopusden.octopus.infrastructure.teamcity.client.dto.locator.ProjectLocator
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Docker-free check of the project description wire format against a local HTTP server.
 */
class TeamcityProjectDescriptionWireTest {
    private class RecordedRequest(
        val method: String,
        val path: String,
        val contentType: String?,
        val body: String,
    )

    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private var responseBody = ""
    private lateinit var server: HttpServer
    private lateinit var client: TeamcityClassicClient

    @BeforeEach
    fun setUp() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
        val apiUrl = "http://${server.address.address.hostAddress}:${server.address.port}"
        client = TeamcityClassicClient(
            object : ClientParametersProvider {
                override fun getApiUrl() = apiUrl

                override fun getAuth() = StandardBasicCredCredentialProvider("admin", "admin")
            },
        )
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    private fun handle(exchange: HttpExchange) {
        val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        requests.add(
            RecordedRequest(
                exchange.requestMethod,
                exchange.requestURI.rawPath,
                exchange.requestHeaders.getFirst("Content-Type"),
                body,
            ),
        )
        val response = responseBody.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(200, if (response.isEmpty()) -1 else response.size.toLong())
        if (response.isNotEmpty()) {
            exchange.responseBody.write(response)
        }
        exchange.close()
    }

    private fun assertDescriptionRequest(expectedPath: String) {
        assertEquals(1, requests.size)
        val request = requests.single()
        assertEquals("PUT", request.method)
        assertEquals(expectedPath, request.path)
        assertEquals("text/plain", request.contentType?.substringBefore(";")?.trim())
        assertEquals(DESCRIPTION, request.body)
    }

    @Test
    fun testSetProjectDescriptionById() {
        client.setProjectDescription("MyProject", DESCRIPTION)
        assertDescriptionRequest("/app/rest/latest/projects/id%3AMyProject/description")
    }

    @Test
    fun testSetProjectDescriptionByLocator() {
        client.setProjectDescription(ProjectLocator(id = "MyProject"), DESCRIPTION)
        assertDescriptionRequest("/app/rest/latest/projects/id%3AMyProject/description")
    }

    @Test
    fun testGetProjectWithDescription() {
        responseBody = projectJson("\"description\":\"${DESCRIPTION_JSON}\",")
        val project = client.getProject("MyProject")
        assertEquals("GET", requests.single().method)
        assertEquals("/app/rest/latest/projects/id%3AMyProject", requests.single().path)
        assertEquals(DESCRIPTION, project.description)
    }

    @Test
    fun testGetProjectWithoutDescription() {
        responseBody = projectJson("")
        assertNull(client.getProject("MyProject").description)
    }

    @Test
    fun testGetProjectWithNestedProjects() {
        responseBody = projectJson(
            "\"description\":\"root\",",
            "\"parentProject\":${projectJson("\"description\":\"parent\",", id = "Parent")}," +
                "\"projects\":{\"count\":1,\"project\":[${projectJson("\"description\":\"child\",", id = "Child")}]},",
        )
        val project = client.getProject("MyProject")
        assertEquals("root", project.description)
        assertEquals("parent", project.parentProject?.description)
        assertEquals("Parent", project.parentProject?.id)
        val child = project.projects!!.projects.single()
        assertEquals("child", child.description)
        assertEquals("Child", child.id)
    }

    @Test
    fun testDescriptionIsNotPartOfEquality() {
        responseBody = projectJson("\"description\":\"a\",")
        val withDescription = client.getProject("MyProject")
        responseBody = projectJson("")
        assertEquals(client.getProject("MyProject"), withDescription)
    }

    private fun projectJson(
        descriptionField: String,
        extraFields: String = "",
        id: String = "MyProject",
    ) = "{\"id\":\"$id\",\"name\":\"My Project\",$descriptionField$extraFields" +
        "\"href\":\"/app/rest/latest/projects/id%3AMyProject\",\"webUrl\":\"http://localhost/project.html?projectId=MyProject\"}"

    private companion object {
        const val DESCRIPTION = "state=\"started\" {a=b} back\\slash é中文 ☃\nsecond line"
        const val DESCRIPTION_JSON = "state=\\\"started\\\" {a=b} back\\\\slash \\u00e9\\u4e2d\\u6587 \\u2603\\nsecond line"
    }
}
