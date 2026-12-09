package org.octopusden.octopus.infrastructure.teamcity.client

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.octopusden.octopus.infrastructure.client.commons.ClientParametersProvider
import org.octopusden.octopus.infrastructure.client.commons.StandardBearerTokenCredentialProvider

class TeamcityClassicClientConstructionTest {
    @Test
    fun constructsWithoutNetworkAccess() {
        val provider =
            object : ClientParametersProvider {
                override fun getApiUrl() = "http://localhost:1"

                override fun getAuth() = StandardBearerTokenCredentialProvider("token")
            }
        assertNotNull(TeamcityClassicClient(provider))
    }
}
