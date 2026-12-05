package com.scanlist.app

import com.scanlist.app.domain.model.FolderKind
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.share.ShareCodec
import com.scanlist.app.domain.share.ShareFrames
import com.scanlist.app.domain.share.ShareInvite
import com.scanlist.app.domain.share.ShareInvites
import com.scanlist.app.domain.share.SharedComparison
import com.scanlist.app.domain.share.SharedFolder
import com.scanlist.app.domain.share.SharedItem
import com.scanlist.app.domain.share.SharedMovement
import com.scanlist.app.domain.share.SharedPayload
import com.scanlist.app.domain.share.SharedReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ShareCodecTest {

    private fun folder(count: Int, named: Int = 0, moves: Int = 0) = SharedFolder(
        name = "Batteries é ; « test »",
        kind = FolderKind.SCAN,
        defaultScanMode = ScanMode.BARCODE,
        createdAt = 1_764_000_000_000,
        ocrPattern = null,
        ocrGroupIndex = 0,
        qrPattern = null,
        barcodePattern = "^BAT-\\d{4}-\\d{4}$",
        items = List(count) { i ->
            SharedItem(
                value = "BAT-2024-%04d".format(i + 1),
                rawValue = "BAT-2024-%04d".format(i + 1),
                mode = ScanMode.BARCODE,
                symbology = if (i % 2 == 0) "CODE_128" else null,
                scannedAt = 1_764_000_000_000 + i * 7_000L,
                assignedName = if (i < named) "NOM$i Prénom" else null,
            )
        },
        movements = List(moves) { j ->
            SharedMovement(
                value = "BAT-2024-%04d".format(j % maxOf(count, 1) + 1),
                kind = if (j % 3 == 2) MovementKind.REINTEGRATION else MovementKind.PERCEPTION,
                name = "NOM${j % 30} Prénom",
                movedAt = 1_764_100_000_000 + j * 60_000L,
                origin = if (j % 5 == 0) MovementOrigin.MANUAL else MovementOrigin.SCAN,
            )
        },
    )

    @Test
    fun `un dossier entier fait l aller retour sans rien perdre`() {
        val sent = SharedPayload.Folder(folder(300, named = 60, moves = 150))
        val back = ShareCodec.decode(ShareCodec.encode(sent))
        assertEquals(ShareCodec.Decoded.Ok(sent), back)
    }

    @Test
    fun `une comparaison fait l aller retour avec ses rouges et ses verts`() {
        val sent = SharedPayload.Comparison(
            SharedComparison(
                name = "Comparaison Radios",
                createdAt = 42,
                scanMode = ScanMode.OCR,
                ocrPattern = "\\b(M)\\s*(\\d{4})\\b",
                ocrGroupIndex = 0,
                references = listOf(
                    SharedReference("R-4801", "Rack A", ReferenceState.FOUND, 1000),
                    SharedReference("R-4802", null, ReferenceState.MISSING, null),
                ),
            ),
        )
        assertEquals(ShareCodec.Decoded.Ok(sent), ShareCodec.decode(ShareCodec.encode(sent)))
    }

    @Test
    fun `un dossier vide passe aussi, avec sa formule`() {
        val sent = SharedPayload.Folder(folder(0))
        assertEquals(ShareCodec.Decoded.Ok(sent), ShareCodec.decode(ShareCodec.encode(sent)))
    }

    @Test
    fun `un octet abime en route est refuse`() {
        val bytes = ShareCodec.encode(SharedPayload.Folder(folder(50, named = 10, moves = 20)))
        for (position in listOf(14, bytes.size / 2, bytes.size - 1)) {
            val damaged = bytes.copyOf().also { it[position] = (it[position].toInt() xor 0x01).toByte() }
            assertEquals("octet $position", ShareCodec.Decoded.Corrupted, ShareCodec.decode(damaged))
        }
    }

    @Test
    fun `un contenu intact mais dont l empreinte ne correspond pas est refuse`() {
        val bytes = ShareCodec.encode(SharedPayload.Folder(folder(10)))
        // L'empreinte est aux octets 6 a 9 : le contenu se decompresserait tres bien.
        bytes[9] = (bytes[9].toInt() xor 0x01).toByte()
        assertEquals(ShareCodec.Decoded.Corrupted, ShareCodec.decode(bytes))
    }

    @Test
    fun `un bloc coupe ou etranger est refuse`() {
        val bytes = ShareCodec.encode(SharedPayload.Folder(folder(20)))
        assertEquals(ShareCodec.Decoded.Corrupted, ShareCodec.decode(bytes.copyOf(bytes.size - 3)))
        assertEquals(ShareCodec.Decoded.Corrupted, ShareCodec.decode(bytes + byteArrayOf(0)))
        assertEquals(ShareCodec.Decoded.Corrupted, ShareCodec.decode(ByteArray(0)))
        assertEquals(ShareCodec.Decoded.Corrupted, ShareCodec.decode("bonjour tout le monde".toByteArray()))
    }

    @Test
    fun `un bloc d une autre version est reconnu comme tel`() {
        val bytes = ShareCodec.encode(SharedPayload.Folder(folder(3)))
        bytes[4] = 2
        assertEquals(ShareCodec.Decoded.OtherVersion(2), ShareCodec.decode(bytes))
    }

    @Test
    fun `un gros dossier se compresse et tient en peu de morceaux`() {
        val bytes = ShareCodec.encode(SharedPayload.Folder(folder(3000, named = 600, moves = 2000)))
        // Mesure, pas une promesse : des numeros qui se suivent se compressent bien.
        assertTrue("taille ${bytes.size}", bytes.size < 200_000)
        val frames = ShareFrames.split(bytes)
        assertTrue(frames.all { it.size <= ShareFrames.MAX_FRAME_BYTES })
    }

    // ------------------------------------------------------------------ morceaux

    @Test
    fun `les morceaux se remettent en ordre quel que soit l ordre d arrivee`() {
        val block = ByteArray(100_000).also { Random(7).nextBytes(it) }
        val frames = ShareFrames.split(block).shuffled(Random(3))
        val assembler = ShareFrames.Assembler()
        var result: ShareFrames.Assembler.Step? = null
        frames.forEach { result = assembler.accept(it) }
        val complete = result as ShareFrames.Assembler.Step.Complete
        assertTrue(complete.block.contentEquals(block))
    }

    @Test
    fun `un morceau recu deux fois ne compte qu une fois`() {
        val frames = ShareFrames.split(ByteArray(70_000) { it.toByte() })
        val assembler = ShareFrames.Assembler()
        assertEquals(ShareFrames.Assembler.Step.Progress(1, frames.size), assembler.accept(frames[0]))
        assertEquals(ShareFrames.Assembler.Step.Progress(1, frames.size), assembler.accept(frames[0]))
    }

    @Test
    fun `ce qui n est pas un morceau est ignore, et l accuse se reconnait`() {
        val assembler = ShareFrames.Assembler()
        assertEquals(ShareFrames.Assembler.Step.Ignored, assembler.accept(ShareFrames.ack))
        assertEquals(ShareFrames.Assembler.Step.Ignored, assembler.accept("SFD".toByteArray()))
        assertTrue(ShareFrames.isAck(ShareFrames.ack))
        assertTrue(!ShareFrames.isAck(ShareFrames.split(ByteArray(3))[0]))
    }

    @Test
    fun `un petit bloc part en un seul morceau`() {
        val frames = ShareFrames.split(ByteArray(500))
        assertEquals(1, frames.size)
        val step = ShareFrames.Assembler().accept(frames[0]) as ShareFrames.Assembler.Step.Complete
        assertEquals(500, step.block.size)
    }

    // ------------------------------------------------------------------ QR code

    @Test
    fun `le code relie sans porter le dossier, et se relit`() {
        val invite = ShareInvite(ShareInvites.newToken(Random(1)), ShareInvite.Kind.FOLDER, "Batteries ; magasin 2")
        val text = ShareInvites.encode(invite)
        assertEquals(ShareInvites.Read.Ok(invite), ShareInvites.read(text))
        assertTrue("court : ${text.length}", text.length < 80)
    }

    @Test
    fun `un code d une autre version est reconnu, tout autre code est ignore`() {
        assertEquals(ShareInvites.Read.OtherVersion(2), ShareInvites.read("SUIVIEMAT;2;ABCDEFGHJKMN;D;Batteries"))
        listOf(
            "BAT-2024-0148",
            "https://exemple.invalid",
            "SUIVIEMAT;1;COURT;D;Batteries",
            "SUIVIEMAT;1;ABCDEFGHJKM0;D;Batteries",
            "SUIVIEMAT;1;ABCDEFGHJKMN;X;Batteries",
            "SUIVIEMAT;1;ABCDEFGHJKMN;D",
            "",
        ).forEach { text ->
            assertEquals(text, ShareInvites.Read.NotAnInvite, ShareInvites.read(text))
        }
    }

    @Test
    fun `deux partages n ont jamais le meme jeton`() {
        val tokens = List(1000) { ShareInvites.newToken() }.toSet()
        assertEquals(1000, tokens.size)
    }
}
