package com.scanlist.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.HolderChange
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * La mise a jour s'installe par-dessus l'application : la base du telephone doit passer
 * a la version suivante sans rien perdre. Ce test construit la base exactement comme la
 * version precedente l'a ecrite (a partir de son schema exporte), puis l'ouvre par le
 * meme chemin que l'application. Room controle alors lui-meme que le resultat de la
 * migration est bien le schema attendu, et refuse d'ouvrir sinon.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun effacer() {
        context.deleteDatabase(ScanListDatabase.NAME)
    }

    /** Cree la base de la version [version] d'apres `app/schemas`, puis la remplit. */
    private fun creerBase(version: Int, remplir: (SupportSQLiteDatabase) -> Unit) {
        val schema = JSONObject(
            File("schemas/com.scanlist.app.data.db.ScanListDatabase/$version.json").readText(),
        ).getJSONObject("database")

        val callback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val entity = entities.getJSONObject(i)
                    val table = entity.getString("tableName")
                    db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                    val indices = entity.getJSONArray("indices")
                    for (j in 0 until indices.length()) {
                        val sql = indices.getJSONObject(j).getString("createSql")
                        db.execSQL(sql.replace("\${TABLE_NAME}", table))
                    }
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(ScanListDatabase.NAME)
                .callback(callback)
                .build(),
        )
        remplir(helper.writableDatabase)
        helper.close()
    }

    private fun remplirVersion1(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO folders (id, name, kind, defaultScanMode, createdAt, updatedAt) " +
                "VALUES (1, 'Radios', 'SCAN', 'OCR', 1000, 3000)",
        )
        db.execSQL(
            "INSERT INTO scan_items (id, folderId, value, rawValue, mode, symbology, regexRuleId, scannedAt) " +
                "VALUES (1, 1, '000 000 271 604 318 C', ' 000 000 271 604 318 C', 'OCR', NULL, 7, 2000)",
        )
        db.execSQL(
            "INSERT INTO scan_items (id, folderId, value, rawValue, mode, symbology, regexRuleId, scannedAt) " +
                "VALUES (2, 1, 'BAT-0002', 'BAT-0002', 'QR_CODE', 'QR_CODE', NULL, 3000)",
        )
        db.execSQL(
            "INSERT INTO regex_rules (id, name, pattern, groupIndex, createdAt, lastUsedAt) " +
                "VALUES (7, 'Radio', '\\d{3}', 0, 500, 2000)",
        )
        db.execSQL(
            "INSERT INTO comparison_sessions (id, name, sourceKind, sourceRef, resultFolderId, createdAt) " +
                "VALUES (4, 'Comparaison Radios', 'LOCAL_FOLDER', '1', NULL, 4000)",
        )
        db.execSQL(
            "INSERT INTO reference_entries (id, sessionId, value, label, state, matchedAt) " +
                "VALUES (9, 4, 'BAT-0002', NULL, 'FOUND', 4500)",
        )
        // La table dormante n'etait plus alimentee, mais rien n'interdit qu'une tres
        // ancienne installation y ait laisse une ligne : elle doit partir sans erreur.
        db.execSQL(
            "INSERT INTO intruder_entries (id, sessionId, value, mode, scannedAt) " +
                "VALUES (1, 4, 'INCONNU', 'OCR', 4600)",
        )
    }

    private fun tables(db: ScanListDatabase): List<String> {
        val found = mutableListOf<String>()
        db.openHelper.readableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .use { cursor -> while (cursor.moveToNext()) found += cursor.getString(0) }
        return found
    }

    @Test
    fun `une base de la version 1 garde tout apres la mise a jour`() = runBlocking {
        creerBase(1, ::remplirVersion1)

        val db = ScanListDatabase.open(context)
        try {
            val folder = db.folderDao().getById(1)!!
            assertEquals("Radios", folder.name)
            assertEquals(ScanMode.OCR, folder.defaultScanMode)
            assertEquals(3000L, folder.updatedAt)

            val items = db.scanItemDao().getByFolder(1)
            assertEquals(listOf("000 000 271 604 318 C", "BAT-0002"), items.map { it.value })
            assertEquals(" 000 000 271 604 318 C", items[0].rawValue)
            assertEquals(7L, items[0].regexRuleId)
            assertEquals(listOf(ScanMode.OCR, ScanMode.QR_CODE), items.map { it.mode })
            assertEquals(listOf(2000L, 3000L), items.map { it.scannedAt })
            // Les lignes deja scannees arrivent sans nom.
            assertEquals(listOf<String?>(null, null), items.map { it.assignedName })

            assertEquals("\\d{3}", db.regexRuleDao().getById(7)!!.pattern)
            assertEquals("Comparaison Radios", db.comparisonDao().getSession(4)!!.name)
            assertEquals(
                listOf(ReferenceState.FOUND),
                db.comparisonDao().getReferences(4).map { it.state },
            )

            assertEquals(VERSION_COURANTE, db.openHelper.readableDatabase.version)
            assertTrue("intruder_entries" !in tables(db))
            // Deux versions d'un coup : le journal du suivi est la aussi, vide.
            assertTrue(db.movementDao().getByFolder(1).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `apres la mise a jour un nom s ecrit et se relit`() = runBlocking {
        creerBase(1, ::remplirVersion1)

        val db = ScanListDatabase.open(context)
        try {
            assertEquals(1, db.movementDao().setHolder(1, "DURAND Paul"))
            assertEquals(1, db.movementDao().setHolder(2, "MOREAU Léa"))

            val items = db.scanItemDao().getByFolder(1)
            assertEquals(listOf<String?>("DURAND Paul", "MOREAU Léa"), items.map { it.assignedName })

            assertEquals(1, db.movementDao().setHolder(1, null))
            assertNull(db.scanItemDao().getByFolder(1)[0].assignedName)
        } finally {
            db.close()
        }
    }

    // --------------------------------------------- version 2 (application 1.13)

    /** La base telle que la 1.13 la laisse : des numeros, dont certains deja nommes. */
    private fun remplirVersion2(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO folders (id, name, kind, defaultScanMode, createdAt, updatedAt) " +
                "VALUES (1, 'Radios', 'SCAN', 'OCR', 1000, 3000)",
        )
        db.execSQL(
            "INSERT INTO scan_items (id, folderId, value, rawValue, mode, symbology, regexRuleId, scannedAt, assignedName) " +
                "VALUES (1, 1, '000 000 271 604 318 C', '000 000 271 604 318 C', 'OCR', NULL, 7, 2000, 'DURAND Paul')",
        )
        db.execSQL(
            "INSERT INTO scan_items (id, folderId, value, rawValue, mode, symbology, regexRuleId, scannedAt, assignedName) " +
                "VALUES (2, 1, 'BAT-0002', 'BAT-0002', 'QR_CODE', 'QR_CODE', NULL, 3000, NULL)",
        )
        db.execSQL(
            "INSERT INTO regex_rules (id, name, pattern, groupIndex, createdAt, lastUsedAt) " +
                "VALUES (7, 'Radio', '\\d{3}', 0, 500, 2000)",
        )
        db.execSQL(
            "INSERT INTO comparison_sessions (id, name, sourceKind, sourceRef, resultFolderId, createdAt) " +
                "VALUES (4, 'Comparaison Radios', 'LOCAL_FOLDER', '1', NULL, 4000)",
        )
        db.execSQL(
            "INSERT INTO reference_entries (id, sessionId, value, label, state, matchedAt) " +
                "VALUES (9, 4, 'BAT-0002', NULL, 'FOUND', 4500)",
        )
    }

    @Test
    fun `une base de la version 2 garde tout apres la mise a jour`() = runBlocking {
        creerBase(2, ::remplirVersion2)

        val db = ScanListDatabase.open(context)
        try {
            val folder = db.folderDao().getById(1)!!
            assertEquals("Radios", folder.name)
            assertEquals(3000L, folder.updatedAt)

            val items = db.scanItemDao().getByFolder(1)
            assertEquals(listOf("000 000 271 604 318 C", "BAT-0002"), items.map { it.value })
            assertEquals(listOf(2000L, 3000L), items.map { it.scannedAt })
            // Les noms deja poses restent sur leurs numeros : ce sont les articles percus.
            assertEquals(listOf("DURAND Paul", null), items.map { it.assignedName })

            assertEquals("\\d{3}", db.regexRuleDao().getById(7)!!.pattern)
            assertEquals(
                listOf(ReferenceState.FOUND),
                db.comparisonDao().getReferences(4).map { it.state },
            )

            assertEquals(VERSION_COURANTE, db.openHelper.readableDatabase.version)
            // Le journal commence vide : il n'invente pas de mouvement pour un nom ancien.
            assertTrue(db.movementDao().getByFolder(1).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `apres la mise a jour un mouvement s ecrit avec son detenteur`() = runBlocking {
        creerBase(2, ::remplirVersion2)

        val db = ScanListDatabase.open(context)
        try {
            db.movementDao().move(
                HolderChange(
                    itemId = 2,
                    holder = "MOREAU Léa",
                    movements = listOf(
                        MovementEntity(
                            folderId = 1,
                            value = "BAT-0002",
                            kind = MovementKind.PERCEPTION,
                            name = "MOREAU Léa",
                            movedAt = 5000,
                            origin = MovementOrigin.SCAN,
                        ),
                    ),
                ),
            )

            assertEquals("MOREAU Léa", db.scanItemDao().getByFolder(1)[1].assignedName)
            val journal = db.movementDao().getByFolder(1)
            assertEquals(listOf("BAT-0002"), journal.map { it.value })
            assertEquals(listOf(MovementKind.PERCEPTION), journal.map { it.kind })
            assertEquals(listOf(5000L), journal.map { it.movedAt })
        } finally {
            db.close()
        }
    }

    /**
     * Le controle doit mordre : une migration qui oublie une colonne du journal est
     * refusee a l'ouverture, au lieu de laisser l'application s'installer sur une base
     * bancale. Sans ce test, rien ne dirait que les autres prouvent quelque chose.
     */
    @Test
    fun `une migration faussee expres est refusee a l ouverture`() {
        creerBase(2, ::remplirVersion2)

        val faussee = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Il manque `origin`, et les index.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `movements` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`folderId` INTEGER NOT NULL, `value` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, `name` TEXT NOT NULL, `movedAt` INTEGER NOT NULL)",
                )
            }
        }
        // La suite du chemin est la vraie : seule l'etape faussee doit etre en cause.
        val db = Room.databaseBuilder(context, ScanListDatabase::class.java, ScanListDatabase.NAME)
            .addMigrations(ScanListDatabase.MIGRATION_1_2, faussee, ScanListDatabase.MIGRATION_3_4)
            .build()
        try {
            val refus = try {
                db.openHelper.writableDatabase
                null
            } catch (e: IllegalStateException) {
                e
            }
            assertTrue("la migration faussee a ete acceptee", refus != null)
            assertTrue(refus!!.message.orEmpty(), refus.message.orEmpty().contains("movements"))
        } finally {
            db.close()
        }
    }

    // --------------------------------------------- version 3 (application 1.14)

    /** La base telle que la 1.14 la laisse : celle de la 1.13, plus un mouvement et un import. */
    private fun remplirVersion3(db: SupportSQLiteDatabase) {
        remplirVersion2(db)
        db.execSQL(
            "INSERT INTO movements (id, folderId, value, kind, name, movedAt, origin) " +
                "VALUES (1, 1, '000 000 271 604 318 C', 'PERCEPTION', 'DURAND Paul', 5000, 'SCAN')",
        )
        db.execSQL(
            "INSERT INTO folders (id, name, kind, defaultScanMode, createdAt, updatedAt) " +
                "VALUES (2, 'Badges', 'SCAN', 'NFC', 1500, 3500)",
        )
        db.execSQL(
            "INSERT INTO comparison_sessions (id, name, sourceKind, sourceRef, resultFolderId, createdAt) " +
                "VALUES (5, 'Comparaison inventaire.csv', 'CSV_IMPORT', 'inventaire.csv', NULL, 6000)",
        )
    }

    @Test
    fun `une base de la version 3 garde tout apres la mise a jour`() = runBlocking {
        creerBase(3, ::remplirVersion3)

        val db = ScanListDatabase.open(context)
        try {
            assertEquals(VERSION_COURANTE, db.openHelper.readableDatabase.version)

            val radios = db.folderDao().getById(1)!!
            assertEquals("Radios", radios.name)
            assertEquals(3000L, radios.updatedAt)
            // Le mode que le dossier connaissait deja est garde ; ses formules ne s'inventent pas.
            assertEquals(ScanMode.OCR, radios.defaultScanMode)
            assertEquals(
                listOf<String?>(null, null, null),
                listOf(radios.ocrPattern, radios.qrPattern, radios.barcodePattern),
            )
            assertEquals(0, radios.ocrGroupIndex)
            assertEquals(ScanMode.NFC, db.folderDao().getById(2)!!.defaultScanMode)

            val items = db.scanItemDao().getByFolder(1)
            assertEquals(listOf("000 000 271 604 318 C", "BAT-0002"), items.map { it.value })
            assertEquals(listOf("DURAND Paul", null), items.map { it.assignedName })
            assertEquals(listOf("DURAND Paul"), db.movementDao().getByFolder(1).map { it.name })
            assertEquals("\\d{3}", db.regexRuleDao().getById(7)!!.pattern)

            // Une comparaison deja commencee n'a pas encore de mode a elle.
            val sessions = listOf(db.comparisonDao().getSession(4)!!, db.comparisonDao().getSession(5)!!)
            assertEquals(listOf<ScanMode?>(null, null), sessions.map { it.scanMode })
            assertEquals(listOf<String?>(null, null), sessions.map { it.ocrPattern })
            assertEquals(
                listOf(ReferenceState.FOUND),
                db.comparisonDao().getReferences(4).map { it.state },
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun `apres la mise a jour un dossier et une comparaison retiennent mode et formule`() = runBlocking {
        creerBase(3, ::remplirVersion3)

        val db = ScanListDatabase.open(context)
        try {
            db.folderDao().rememberMode(1, ScanMode.BARCODE, 7000)
            db.folderDao().rememberOcrFormula(1, "N° (\\d+)", 1)
            db.folderDao().rememberBarcodeFilter(1, "\\d{13}")
            db.folderDao().rememberQrFilter(2, "")
            db.comparisonDao().rememberMode(5, ScanMode.BARCODE)
            db.comparisonDao().rememberOcrFormula(4, "\\bM\\d{4}\\b", 0)

            val radios = db.folderDao().getById(1)!!
            assertEquals(ScanMode.BARCODE, radios.defaultScanMode)
            assertEquals(7000L, radios.updatedAt)
            // Une formule par mode : celle de l'OCR attend a cote du filtre des codes-barres.
            assertEquals("N° (\\d+)", radios.ocrPattern)
            assertEquals(1, radios.ocrGroupIndex)
            assertEquals("\\d{13}", radios.barcodePattern)
            // Retenir une formule ne fait pas remonter le dossier dans les listes par date.
            assertEquals(3500L, db.folderDao().getById(2)!!.updatedAt)
            assertEquals("", db.folderDao().getById(2)!!.qrPattern)
            assertEquals(ScanMode.BARCODE, db.comparisonDao().getSession(5)!!.scanMode)
            assertEquals("\\bM\\d{4}\\b", db.comparisonDao().getSession(4)!!.ocrPattern)
        } finally {
            db.close()
        }
    }

    /** Meme controle que pour la version 2 : une colonne oubliee doit faire refuser l'ouverture. */
    @Test
    fun `une migration vers la version 4 faussee expres est refusee`() {
        creerBase(3, ::remplirVersion3)

        val faussee = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Il manque le groupe capture, les deux filtres, et tout ce qui concerne
                // les comparaisons.
                db.execSQL("ALTER TABLE `folders` ADD COLUMN `ocrPattern` TEXT")
            }
        }
        val db = Room.databaseBuilder(context, ScanListDatabase::class.java, ScanListDatabase.NAME)
            .addMigrations(ScanListDatabase.MIGRATION_1_2, ScanListDatabase.MIGRATION_2_3, faussee)
            .build()
        try {
            val refus = try {
                db.openHelper.writableDatabase
                null
            } catch (e: IllegalStateException) {
                e
            }
            assertTrue("la migration faussee a ete acceptee", refus != null)
            assertTrue(refus!!.message.orEmpty(), refus.message.orEmpty().contains("folders"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `une installation neuve cree directement la base de la version courante`() = runBlocking {
        val db = ScanListDatabase.open(context)
        try {
            assertTrue(db.scanItemDao().getByFolder(1).isEmpty())
            assertEquals(VERSION_COURANTE, db.openHelper.readableDatabase.version)
            assertTrue("intruder_entries" !in tables(db))
        } finally {
            db.close()
        }
    }

    @Test
    fun `la base migree a exactement les tables d une installation neuve`() = runBlocking {
        val neuve = ScanListDatabase.open(context)
        neuve.scanItemDao().getByFolder(1)
        val attendues = tables(neuve).sorted()
        neuve.close()
        context.deleteDatabase(ScanListDatabase.NAME)

        creerBase(1, ::remplirVersion1)
        val migree = ScanListDatabase.open(context)
        try {
            migree.scanItemDao().getByFolder(1)
            assertEquals(attendues, tables(migree).sorted())
        } finally {
            migree.close()
        }
        context.deleteDatabase(ScanListDatabase.NAME)

        // Meme constat en partant de la 1.13.
        creerBase(2, ::remplirVersion2)
        val depuis2 = ScanListDatabase.open(context)
        try {
            depuis2.scanItemDao().getByFolder(1)
            assertEquals(attendues, tables(depuis2).sorted())
            assertTrue("movements" in attendues)
        } finally {
            depuis2.close()
        }
        context.deleteDatabase(ScanListDatabase.NAME)

        // Et en partant de la 1.14, la version reellement installee.
        creerBase(3, ::remplirVersion3)
        val depuis3 = ScanListDatabase.open(context)
        try {
            depuis3.scanItemDao().getByFolder(1)
            assertEquals(attendues, tables(depuis3).sorted())
        } finally {
            depuis3.close()
        }
    }

    private companion object {
        /** La version de la base que cette application ecrit. */
        const val VERSION_COURANTE = 4
    }
}
