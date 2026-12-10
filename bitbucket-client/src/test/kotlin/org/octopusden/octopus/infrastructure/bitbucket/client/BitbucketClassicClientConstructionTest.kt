package org.octopusden.octopus.infrastructure.bitbucket.client

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class BitbucketClassicClientConstructionTest {
    @Test
    fun constructsWithoutNetworkAccess() {
        val provider =
            object : BitbucketClientParametersProvider {
                override fun getApiUrl() = "http://localhost:1"

                override fun getAuth() = BitbucketBearerTokenCredentialProvider("token")
            }
        assertNotNull(BitbucketClassicClient(provider))
    }
}
