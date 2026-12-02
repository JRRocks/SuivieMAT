package com.scanlist.app

import android.app.Application
import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode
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
import java.io.File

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

            assertEquals(2, db.openHelper.readableDatabase.version)
            assertTrue("intruder_entries" !in tables(db))
        } finally {
            db.close()
        }
    }

    @Test
    fun `apres la mise a jour un nom s ecrit et se relit`() = runBlocking {
        creerBase(1, ::remplirVersion1)

        val db = ScanListDatabase.open(context)
        try {
            assertEquals(1, db.scanItemDao().setAssignedName(1, "DURAND Paul"))
            db.scanItemDao().setAssignedNames(mapOf(2L to "MOREAU Léa"))

            val items = db.scanItemDao().getByFolder(1)
            assertEquals(listOf<String?>("DURAND Paul", "MOREAU Léa"), items.map { it.assignedName })

            assertEquals(1, db.scanItemDao().setAssignedName(1, null))
            assertNull(db.scanItemDao().getByFolder(1)[0].assignedName)
        } finally {
            db.close()
        }
    }

    @Test
    fun `une installation neuve cree directement la base de la version courante`() = runBlocking {
        val db = ScanListDatabase.open(context)
        try {
            assertTrue(db.scanItemDao().getByFolder(1).isEmpty())
            assertEquals(2, db.openHelper.readableDatabase.version)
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
    }
}
