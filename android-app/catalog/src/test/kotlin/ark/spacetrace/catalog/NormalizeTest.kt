package ark.spacetrace.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class NormalizeTest {
    @Test
    fun `normalize keeps letters and digits, drops accents and collapses everything else`() {
        assertEquals("iss zarya", CatalogSearch.normalize("ISS (ZARYA)"))
        assertEquals("cosmos 2251 deb", CatalogSearch.normalize("  COSMOS 2251 DEB  "))
        assertEquals("1998 067a", CatalogSearch.normalize("1998-067A"))
        assertEquals("sao paulo", CatalogSearch.normalize("São Paulo"))
        assertEquals("zurich", CatalogSearch.normalize("Zürich"))
        assertEquals("istanbul", CatalogSearch.normalize("İstanbul"))
        assertEquals("", CatalogSearch.normalize(" -- "))
        assertEquals("a b", CatalogSearch.normalize("a\tb\n"))
        // Letters with no decomposition are separators, as before (ø is not o + mark).
        assertEquals("troms", CatalogSearch.normalize("Tromsø"))
    }
}
