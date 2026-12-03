package ark.spacetrace.app.ui.pictures

import ark.spacetrace.app.R
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.Eligibility
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.catalog.OpsStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A drawing must never pass for a portrait: only the two objects NASA photographed get a photo,
 * and every other caption says the picture is not of this object (brief §5, 3D EXPLORE).
 */
class ObjectPicturesTest {
    private fun obj(id: Long = 99_999L, type: ObjectType = ObjectType.PAYLOAD, groups: List<String> = emptyList(), name: String = "TEST") =
        CatalogObject(id = id, name = name, type = type, opsStatus = OpsStatus.OPERATIONAL, groups = groups, eligibility = Eligibility.ELIGIBLE)

    @Test fun onlyTheStationAndHubbleGetAPhotograph() {
        val iss = ObjectPictures.of(obj(id = ObjectPictures.ISS_ID, groups = listOf("stations")))!!
        assertTrue(iss.photo)
        assertEquals(R.drawable.photo_iss, iss.res)
        assertTrue(iss.caption.contains("Photo: NASA"))
        val hubble = ObjectPictures.of(obj(id = ObjectPictures.HUBBLE_ID, groups = listOf("science")))!!
        assertTrue(hubble.photo)
        assertEquals(R.drawable.photo_hubble, hubble.res)
        // Another object in the stations group is not the station: it gets a drawing, not the station's photo.
        val visitor = ObjectPictures.of(obj(id = 60_000L, groups = listOf("stations")))!!
        assertFalse(visitor.photo)
    }

    @Test fun everyDrawingSaysItIsNotThisObject() {
        val drawings = listOf(
            obj(), obj(groups = listOf("gps-ops")), obj(groups = listOf("weather")),
            obj(type = ObjectType.ROCKET_BODY), obj(type = ObjectType.DEBRIS, id = 1), obj(type = ObjectType.DEBRIS, id = 2),
            obj(type = ObjectType.DEBRIS, id = 3), obj(type = ObjectType.DEBRIS, id = 4),
        ).map { ObjectPictures.of(it)!! }
        for (d in drawings) {
            assertFalse(d.photo)
            assertTrue(d.caption, d.caption.startsWith("A drawing of"))
            assertTrue(d.caption, d.caption.contains("not a picture of this one") || d.caption.contains("Nobody has a picture of this piece"))
            assertFalse(d.caption, d.caption.contains("NASA"))
        }
    }

    @Test fun thePictureFollowsTheCatalogueGroupAndTypeNeverTheName() {
        assertEquals(R.drawable.pic_sat_nav, ObjectPictures.of(obj(groups = listOf("active", "gps-ops")))!!.res)
        assertEquals(R.drawable.pic_sat_eo, ObjectPictures.of(obj(groups = listOf("weather")))!!.res)
        assertEquals(R.drawable.pic_sat_comms, ObjectPictures.of(obj(groups = listOf("active")))!!.res)
        // A name that sounds like a navigation satellite decides nothing.
        assertEquals(R.drawable.pic_sat_comms, ObjectPictures.of(obj(name = "GPS BIIR-2"))!!.res)
        assertEquals(R.drawable.pic_rocket_body, ObjectPictures.of(obj(type = ObjectType.ROCKET_BODY, groups = listOf("gps-ops")))!!.res)
    }

    @Test fun aPieceOfDebrisKeepsItsDrawingAndAllFourAreUsed() {
        val seen = (1L..40L).map { ObjectPictures.of(obj(id = it, type = ObjectType.DEBRIS))!!.res }
        assertEquals(4, seen.toSet().size)
        assertEquals(ObjectPictures.of(obj(id = 7, type = ObjectType.DEBRIS)), ObjectPictures.of(obj(id = 7, type = ObjectType.DEBRIS)))
    }

    @Test fun anObjectOfUnknownTypeHasNoPicture() {
        assertNull(ObjectPictures.of(obj(type = ObjectType.UNKNOWN)))
        assertNull(ObjectPictures.of(obj(type = ObjectType.NOT_PROVIDED)))
        assertNotNull(ObjectPictures.of(obj(type = ObjectType.PAYLOAD)))
    }
}
