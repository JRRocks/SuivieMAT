package com.scanlist.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.ui.theme.AssignedNameTextStyle
import com.scanlist.app.ui.theme.ScanValueTextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Les deux polices de l'application sont des fichiers variables : la graisse se regle
 * par l'axe « wght ». Jusqu'a la 1.12, le texte demi-gras de Source Sans 3 (boutons,
 * titres de ligne) sortait en trait tres fin sur le telephone, sans que rien ne le
 * signale. Ces tests chargent les graisses dans les ordres qui provoquent le defaut — une
 * meme graisse demandee coup sur coup aux deux fichiers — et mesurent ce qui est
 * reellement dessine.
 *
 * Compose garde les polices chargees pour toute la duree des tests : seule la premiere
 * collision se voit. Sur un chargeur fautif, c'est donc l'un ou l'autre des deux premiers
 * tests qui echoue selon leur ordre de passage, jamais aucun (verifie le 2026-12-02 avec
 * un chargeur fausse expres).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class FontWeightsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val sans: FontFamily = AssignedNameTextStyle.fontFamily!!
    private val mono: FontFamily = ScanValueTextStyle.fontFamily!!

    private fun typeface(family: FontFamily, weight: FontWeight): Typeface =
        createFontFamilyResolver(context).resolve(family, weight).value as Typeface

    /** Largeur d'un mot : dans une police a chasse variable, plus le trait est gras, plus il est large. */
    private fun width(typeface: Typeface): Float =
        Paint().apply {
            this.typeface = typeface
            textSize = 100f
        }.measureText("Reprendre le scan")

    /**
     * Quantite d'encre d'un texte dessine. La chasse fixe garde la meme largeur de mot a
     * toutes les graisses : seul ce qui est reellement noirci dit laquelle est dessinee.
     */
    private fun ink(typeface: Typeface): Int {
        val bitmap = Bitmap.createBitmap(640, 200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            this.typeface = typeface
            textSize = 120f
            color = Color.BLACK
            isAntiAlias = false
        }
        canvas.drawText("H0lm8.", 10f, 150f, paint)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.count { Color.red(it) < 128 }
    }

    @Test
    fun `le demi-gras de Source Sans reste un demi-gras apres celui de la chasse fixe`() {
        // L'ordre du telephone : la chasse fixe d'abord, Source Sans 3 juste apres.
        val monoSemiBold = typeface(mono, FontWeight.SemiBold)
        val semiBold = width(typeface(sans, FontWeight.SemiBold))
        val normal = width(typeface(sans, FontWeight.Normal))
        val bold = width(typeface(sans, FontWeight.Bold))

        assertTrue("demi-gras ($semiBold) attendu plus large que le normal ($normal)", semiBold > normal)
        assertTrue("gras ($bold) attendu plus large que le demi-gras ($semiBold)", bold > semiBold)
        assertTrue(ink(monoSemiBold) > 0)
    }

    @Test
    fun `la chasse fixe garde ses graisses apres celles de Source Sans`() {
        // L'ordre inverse, pour les deux graisses que les deux fichiers ont en commun.
        typeface(sans, FontWeight.SemiBold)
        val semiBold = ink(typeface(mono, FontWeight.SemiBold))
        typeface(sans, FontWeight.Medium)
        val medium = ink(typeface(mono, FontWeight.Medium))

        assertTrue("encre du demi-gras ($semiBold) attendue superieure a celle du moyen ($medium)", semiBold > medium)
    }

    @Test
    fun `chaque graisse de Source Sans est plus large que la precedente`() {
        val widths = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
            .map { width(typeface(sans, it)) }

        assertEquals(widths.sorted(), widths)
        assertEquals(4, widths.distinct().size)
    }
}
