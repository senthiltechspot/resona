package app.resona.core.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertFalse

class PageCollectorTest {
    @Test fun collectsOpaquePagesInOrder() = runBlocking {
        val result = collectProviderPages<Int> { request ->
            if (request.cursor == null) ProviderResult.Success(ProviderPage(listOf(1), PageCursor("opaque"), "id"))
            else ProviderResult.Success(ProviderPage(listOf(2), stableSortKey = "id"))
        }
        assertEquals(listOf(1, 2), assertIs<ProviderResult.Success<List<Int>>>(result).value)
    }

    @Test fun rejectsRepeatedCursor() = runBlocking {
        val result = collectProviderPages<Int> {
            ProviderResult.Success(ProviderPage(emptyList(), PageCursor("same"), "id"))
        }
        val failure = assertIs<ProviderResult.Failure>(result)
        assertEquals(ProviderFailure.MalformedData("nextCursor"), failure.reason)
    }

    @Test fun cancellationIsNotConvertedToRemoteFailure() {
        assertFailsWith<CancellationException> {
            runBlocking {
                collectProviderPages<Int> { throw CancellationException("cancel") }
            }
        }
    }

    @Test fun sourceIdentityIsAccountScoped() {
        val first = app.resona.core.model.TrackSourceId(app.resona.core.model.ProviderAccountId("one"), "42")
        val second = app.resona.core.model.TrackSourceId(app.resona.core.model.ProviderAccountId("two"), "42")
        kotlin.test.assertNotEquals(first, second)
    }

    @Test fun capabilitiesRemainUnknownUntilDiscovered() {
        val capabilities = ProviderCapabilities()
        assertEquals(Capability.Unknown, capabilities.lyrics)
        assertEquals(Capability.Unknown, capabilities.playlistWrite)
    }

    @Test fun unsupportedCapabilityDoesNotDependOnProviderClass() {
        val capabilities = ProviderCapabilities(lyrics = Capability.Unsupported)
        assertFalse(capabilities.lyrics == Capability.Supported)
    }

    @Test fun invalidPageSizeIsRejected() {
        assertFailsWith<IllegalArgumentException> { PageRequest(size = 0) }
        assertFailsWith<IllegalArgumentException> { PageRequest(size = 501) }
    }
}
