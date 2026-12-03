package ark.spacetrace.app.ui.pictures

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.R
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType

/**
 * The picture shown for a catalogue object.
 *
 * Only two objects have a photograph of themselves (NASA's own, taken by Space Shuttle crews).
 * Everything else gets a GENERIC picture of its kind, and [caption] always says so: the app has no
 * portrait of each satellite and never passes a drawing off as one (brief §5: "clearly generic
 * illustrations, not invented reconstructions").
 *
 * @property photo true for a real photograph of this very object.
 * @property caption the line under the picture: what it is, and whether it is this object or its kind.
 * @property description what the picture shows, for screen readers.
 */
data class ObjectPicture(@DrawableRes val res: Int, val photo: Boolean, val caption: String, val description: String)

object ObjectPictures {
    const val ISS_ID = 25544L
    const val HUBBLE_ID = 20580L

    /** CelesTrak groups whose satellites look down at the Earth, and those that help find the way. */
    private val EARTH_WATCHING = setOf("weather", "noaa", "goes", "resource", "sarsat", "dmc", "planet", "spire")
    private val NAVIGATION = setOf("gps-ops", "gnss", "glo-ops", "galileo", "beidou", "sbas", "nnss", "musson")

    /** `null` for an object of unknown type: we do not know what kind of thing it is, so no picture can stand for it. */
    fun of(o: CatalogObject): ObjectPicture? = when {
        o.id == ISS_ID -> ObjectPicture(
            R.drawable.photo_iss, true,
            "A real photo of the space station, taken from Space Shuttle Atlantis in 2010. Photo: NASA.",
            "Photograph of the International Space Station above the clouds of Earth: a long beam with large solar panels at both ends.",
        )
        o.id == HUBBLE_ID -> ObjectPicture(
            R.drawable.photo_hubble, true,
            "A real photo of the Hubble Space Telescope, taken from Space Shuttle Atlantis in 2009. Photo: NASA.",
            "Photograph of the Hubble Space Telescope: a silver tube with an open lid and two flat solar panels.",
        )
        o.type == ObjectType.ROCKET_BODY -> ObjectPicture(
            R.drawable.pic_rocket_body, false,
            "A drawing of a used rocket part. It is not a picture of this one.",
            "Drawing of a used rocket part: a pale tank with an engine bell at one end.",
        )
        o.type == ObjectType.DEBRIS -> debris(o.id)
        o.type == ObjectType.PAYLOAD -> when {
            o.groups.any { it in NAVIGATION } -> ObjectPicture(
                R.drawable.pic_sat_nav, false,
                "A drawing of a navigation satellite. It is not a picture of this one.",
                "Drawing of a satellite with a gold body, a small dish and two blue solar panels.",
            )
            o.groups.any { it in EARTH_WATCHING } -> ObjectPicture(
                R.drawable.pic_sat_eo, false,
                "A drawing of a satellite that watches Earth. It is not a picture of this one.",
                "Drawing of a satellite with a gold body, a camera lens and two blue solar panels.",
            )
            else -> ObjectPicture(
                R.drawable.pic_sat_comms, false,
                "A drawing of a satellite. It is not a picture of this one.",
                "Drawing of a satellite with a gold body, a white dish and two blue solar panels.",
            )
        }
        else -> null
    }

    /** One of four drawings, always the same one for the same piece. What a real piece looks like is not known. */
    private fun debris(id: Long): ObjectPicture {
        val (res, what) = when ((id % 4 + 4) % 4) {
            0L -> R.drawable.pic_debris_fragment to "a torn piece of metal"
            1L -> R.drawable.pic_debris_plate to "a bent metal plate"
            2L -> R.drawable.pic_debris_bolt to "a bolt"
            else -> R.drawable.pic_debris_rock to "a rough lump"
        }
        return ObjectPicture(
            res, false,
            "A drawing of space debris. Nobody has a picture of this piece, so we do not know its shape.",
            "Drawing of a piece of space debris: $what.",
        )
    }
}

/**
 * A large picture of the object with its caption: a photograph fills the frame; a generic drawing
 * floats on a small patch of starry sky.
 */
@Composable
fun ObjectPictureCard(picture: ObjectPicture, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val shape = RoundedCornerShape(20.dp)
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (picture.photo) 1200f / 797f else 2.1f).clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xFF050B1E), Color(0xFF12224A))))
                .border(1.dp, p.outline, shape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(picture.res),
                contentDescription = picture.description,
                contentScale = if (picture.photo) ContentScale.Crop else ContentScale.Fit,
                alpha = if (p.isNight) 0.7f else 1f,
                modifier = if (picture.photo) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(14.dp),
            )
        }
        Text(picture.caption, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
    }
}

/** A small picture for a card's corner or a list row. Decorative: the words beside it say what the object is. */
@Composable
fun ObjectPictureThumb(picture: ObjectPicture, size: Dp, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    val shape = RoundedCornerShape(size * 0.24f)
    Box(
        modifier.size(size).clip(shape).background(Brush.verticalGradient(listOf(Color(0xFF050B1E), Color(0xFF12224A)))).border(1.dp, p.outline, shape)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(picture.res),
            contentDescription = null,
            contentScale = if (picture.photo) ContentScale.Crop else ContentScale.Fit,
            alpha = if (p.isNight) 0.7f else 1f,
            modifier = if (picture.photo) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(size * 0.08f),
        )
    }
}
