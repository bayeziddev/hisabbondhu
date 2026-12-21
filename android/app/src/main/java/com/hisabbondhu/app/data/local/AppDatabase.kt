package com.hisabbondhu.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PartyEntity::class, ProductEntity::class, TxEntity::class],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): LedgerDao

    companion object {
        /** v2: several products in one sale (memo). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `memoId` TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_memoId` ON `transactions` (`memoId`)")
            }
        }

        /** v3: who a personal expense was for. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `member` TEXT")
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        fun build(context: Context, file: String): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, file)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
