package com.scanlist.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.scanlist.app.data.db.dao.ComparisonDao
import com.scanlist.app.data.db.dao.FolderDao
import com.scanlist.app.data.db.dao.MovementDao
import com.scanlist.app.data.db.dao.RegexRuleDao
import com.scanlist.app.data.db.dao.ScanItemDao
import com.scanlist.app.data.db.entity.ComparisonSessionEntity
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ReferenceEntryEntity
import com.scanlist.app.data.db.entity.RegexRuleEntity
import com.scanlist.app.data.db.entity.ScanItemEntity

@Database(
    entities = [
        FolderEntity::class,
        ScanItemEntity::class,
        RegexRuleEntity::class,
        ComparisonSessionEntity::class,
        ReferenceEntryEntity::class,
        MovementEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class ScanListDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao

    abstract fun scanItemDao(): ScanItemDao

    abstract fun regexRuleDao(): RegexRuleDao

    abstract fun comparisonDao(): ComparisonDao

    abstract fun movementDao(): MovementDao

    companion object {
        const val NAME = "scanlist.db"

        /**
         * Version 1 -> 2 (application 1.13) : le nom attribue a un numero.
         *
         * La colonne est ajoutee sans valeur par defaut : les lignes deja scannees
         * restent sans nom, aucune donnee n'est reecrite. La table `intruder_entries`,
         * dormante depuis la decision 14, part a cette occasion comme prevu par la
         * decision 15 ; elle n'a jamais rien contenu d'utile.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `scan_items` ADD COLUMN `assignedName` TEXT")
                db.execSQL("DROP TABLE IF EXISTS `intruder_entries`")
            }
        }

        /**
         * Version 2 -> 3 (application 1.14) : le journal du suivi (decision 38).
         *
         * Une table de plus, rien d'autre : aucune ligne existante n'est reecrite. Les
         * noms deja poses restent ou ils sont, sur leurs numeros ; le journal commence
         * vide, il n'invente pas de mouvements pour ce qui s'est passe avant lui.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `movements` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`folderId` INTEGER NOT NULL, " +
                        "`value` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`movedAt` INTEGER NOT NULL, " +
                        "`origin` TEXT NOT NULL, " +
                        "FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_movements_folderId_value` " +
                        "ON `movements` (`folderId`, `value`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_movements_folderId` " +
                        "ON `movements` (`folderId`)",
                )
            }
        }

        /**
         * Toutes les migrations, dans l'ordre. Une migration oubliee ici fait echouer
         * DatabaseMigrationTest, et non le premier lancement sur le telephone.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        /**
         * Ouvre la base de l'application. Pas de repli destructif : une migration
         * manquante doit se voir, jamais effacer les dossiers du telephone.
         */
        fun open(context: Context): ScanListDatabase =
            Room.databaseBuilder(context, ScanListDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
