package com.hisabbondhu.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PartyEntity::class, ProductEntity::class, TxEntity::class, MealEntity::class],
    version = 4,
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

        /** v4: mess — member details, how an expense is shared, who wrote it, and the meal sheet. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `parties` ADD COLUMN `extra` TEXT")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `split` TEXT")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `author` TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `meals` (`partyId` TEXT NOT NULL, `day` INTEGER NOT NULL, `slots` TEXT NOT NULL, " +
                        "`guests` TEXT NOT NULL, `author` TEXT, `updatedAt` INTEGER NOT NULL, `deviceId` TEXT NOT NULL, " +
                        "`syncState` TEXT NOT NULL, PRIMARY KEY(`partyId`, `day`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meals_day` ON `meals` (`day`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meals_syncState` ON `meals` (`syncState`)")
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

        fun build(context: Context, file: String): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, file)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
