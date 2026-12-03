package ark.spacetrace.app.ui.pictures

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ark.spacetrace.app.R
import ark.spacetrace.app.ui.theme.LocalSpace

/**
 * The app's own artwork, cut from the owner's pictures in `logos/` by
 * `tools/assets/make_brand_assets.py`. Both are pictures of words or of a made-up crew, so each
 * carries a description for screen readers. The night-vision theme shows them dimmed.
 */
object BrandPictures {
    const val HERO_ASPECT = 1000f / 787f
    const val LOCKUP_ASPECT = 800f / 336f
    const val HERO_WORDS = "Three young explorers in space suits look out over Earth. One holds a tablet and one points at a star."
    const val LOCKUP_WORDS = "Ark's Space-Trace. The heavens declare his righteousness, and all the people see his glory. Psalm 97:6."
}

/** The crew over Earth. Give it a width; the height follows the picture. */
@Composable
fun BrandHero(modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.brand_hero),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        alpha = if (LocalSpace.current.isNight) NIGHT_ALPHA else 1f,
        modifier = modifier.aspectRatio(BrandPictures.HERO_ASPECT).semantics { contentDescription = BrandPictures.HERO_WORDS },
    )
}

/** The name badge. Give it a width or a height; the other side follows the picture. */
@Composable
fun BrandLockup(modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.brand_lockup),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        alpha = if (LocalSpace.current.isNight) NIGHT_ALPHA else 1f,
        modifier = modifier.aspectRatio(BrandPictures.LOCKUP_ASPECT).semantics { contentDescription = BrandPictures.LOCKUP_WORDS },
    )
}

private const val NIGHT_ALPHA = 0.5f
