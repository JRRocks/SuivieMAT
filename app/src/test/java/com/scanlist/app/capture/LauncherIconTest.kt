package com.scanlist.app.capture

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.VectorDrawable
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * L'icone de l'application (decision 43), dessinee par Android lui-meme, pour la placer a
 * cote de l'apercu valide : PNG sous app/build/captures/ (icone-*.png).
 *
 * Elle garde aussi ce qu'une icone adaptative exige et qu'aucun ecran ne montre : un dessin
 * qui tient dans la zone sure (sinon un lanceur a icones rondes le rogne), et des coches
 * decoupees dans le calque monochrome (le lanceur le teinte d'une seule couleur : une coche
 * peinte y disparaitrait).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class LauncherIconTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun icon() = ContextCompat.getDrawable(context, R.mipmap.ic_launcher) as AdaptiveIconDrawable

    /** Un calque sur toute sa grille de 108 dp, a [PX] pixels par dp. */
    private fun layer(drawable: Drawable): Bitmap {
        val image = Bitmap.createBitmap(GRID * PX, GRID * PX, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, image.width, image.height)
        drawable.draw(Canvas(image))
        return image
    }

    private fun alphaAt(image: Bitmap, x: Float, y: Float) = Color.alpha(image.getPixel((x * PX).toInt(), (y * PX).toInt()))

    @Test
    fun `le logo est vectoriel, avec un calque pour l'icone a theme`() {
        val icon = icon()
        assertTrue(icon.foreground is VectorDrawable)
        assertTrue(icon.monochrome is VectorDrawable)
        assertEquals(0xFFE6EAF4.toInt(), (icon.background as ColorDrawable).color)
    }

    @Test
    fun `le dessin tient dans la zone sure des icones adaptatives`() {
        for (drawable in listOf(icon().foreground, icon().monochrome!!)) {
            val image = layer(drawable)
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            var drawn = 0
            for (i in pixels.indices) {
                if (Color.alpha(pixels[i]) == 0) continue
                drawn++
                val x = i % image.width
                val y = i / image.width
                val distance = hypot((x + 0.5f) / PX - CENTER, (y + 0.5f) / PX - CENTER)
                assertTrue("pixel ($x, $y) a $distance dp du centre", distance <= SAFE_RADIUS)
            }
            assertTrue("rien n'est dessine", drawn > 0)
        }
    }

    @Test
    fun `les coches sont des trous dans les ronds, en couleurs comme en monochrome`() {
        val color = layer(icon().foreground)
        val mono = layer(icon().monochrome!!)
        for (row in listOf(41f, 54f)) {
            // Sommet de la coche : evide. Haut du rond : plein, vert en couleurs.
            assertEquals(0, alphaAt(color, 39.2f, row + 2.2f))
            assertEquals(0, alphaAt(mono, 39.2f, row + 2.2f))
            assertEquals(255, alphaAt(mono, 40f, row - 4.5f))
            assertEquals(0xFF2F9A55.toInt(), color.getPixel(40 * PX, ((row - 4.5f) * PX).toInt()))
        }
    }

    @Test
    fun `capture de l'icone, telle qu'un lanceur l'affiche`() {
        val icon = icon()
        val scale = SIZE / VISIBLE
        // Le masque d'Android sous Robolectric est le carre a petits coins d'AOSP, que ni le S25
        // ni un Pixel n'utilisent : les deux formes de l'apercu sont posees ici.
        val s25 = squircle(scale)
        val round = Path().apply { addCircle(SIZE / 2f, SIZE / 2f, SIZE / 2f, Path.Direction.CW) }
        write(masked(listOf(icon.background, icon.foreground), s25), "icone-s25")
        write(masked(listOf(icon.background, icon.foreground), round), "icone-rond")
        // Icone a theme : couleurs d'exemple, le lanceur prend celles du theme du telephone.
        val theme = icon.monochrome!!.mutate()
        theme.colorFilter = PorterDuffColorFilter(0xFFD9E2FF.toInt(), PorterDuff.Mode.SRC_IN)
        write(masked(listOf(ColorDrawable(0xFF2E3A55.toInt()), theme), s25), "icone-theme")
    }

    /** Calques empiles sur la grille, ramenes a la zone visible (72 dp) et masques par [shape]. */
    private fun masked(layers: List<Drawable>, shape: Path): Bitmap {
        val image = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val scale = SIZE / VISIBLE
        canvas.clipPath(shape)
        val full = (GRID * scale).toInt()
        val offset = -((GRID - VISIBLE) / 2 * scale).toInt()
        for (drawable in layers) {
            drawable.setBounds(offset, offset, offset + full, offset + full)
            drawable.draw(canvas)
        }
        return image
    }

    /** Superellipse d'exposant 4 : meme forme que dans docs/previews/logo/ et docs/logo/suiviemat.svg. */
    private fun squircle(scale: Float): Path {
        val path = Path()
        val half = VISIBLE / 2 * scale
        for (i in 0 until 256) {
            val t = 2 * Math.PI * i / 256
            val x = half + half * sign(cos(t)) * abs(cos(t)).pow(0.5)
            val y = half + half * sign(sin(t)) * abs(sin(t)).pow(0.5)
            if (i == 0) path.moveTo(x.toFloat(), y.toFloat()) else path.lineTo(x.toFloat(), y.toFloat())
        }
        path.close()
        return path
    }

    private fun write(image: Bitmap, name: String) {
        File("build/captures").mkdirs()
        File("build/captures/$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val GRID = 108
        const val VISIBLE = 72f
        const val CENTER = 54f
        const val SAFE_RADIUS = 33f
        const val PX = 4
        const val SIZE = 432
    }
}
