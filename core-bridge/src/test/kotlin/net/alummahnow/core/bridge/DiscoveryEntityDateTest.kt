package net.alummahnow.core.bridge

import kotlinx.serialization.json.Json
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** The date a viewer reads on a card: the publish date, else the upload date, else none. */
class DiscoveryEntityDateTest {
    private fun shown(json: String) = Json.decodeFromString<DiscoveryEntity>(json).shownDate

    @Test fun `publish date first`() = assertEquals(
        "2026-12-02T10:00:00Z",
        shown("""{"id":"v1","dateCreated":"2026-12-01T10:00:00Z","publishedAt":"2026-12-02T10:00:00Z"}""")
    )

    @Test fun `upload date without a publish date`() {
        assertEquals("2026-12-01T10:00:00Z", shown("""{"id":"v1","dateCreated":"2026-12-01T10:00:00Z","publishedAt":null}"""))
        assertEquals("2026-12-01T10:00:00Z", shown("""{"id":"v1","dateCreated":"2026-12-01T10:00:00Z","publishedAt":""}"""))
    }

    @Test fun `no date`() = assertEquals(null, shown("""{"id":"v1"}"""))
}
