package it.togo.app.data.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShoppingItemCategoryMigrationTest {

    @Before
    fun setup() {
        stopKoin()
    }

    @Test
    fun `migration 6 to 7 adds snapshot columns and backfills productName without losing rows`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration-6-7-test.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS TAXONOMY_LEVEL_1 (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, sortOrder INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS TAXONOMY_LEVEL_2 (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, level1_id INTEGER NOT NULL, name TEXT NOT NULL, sortOrder INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS TAXONOMY_LEVEL_3 (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, level2_id INTEGER NOT NULL, name TEXT NOT NULL, sortOrder INTEGER NOT NULL, is_user_defined INTEGER NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS CANONICAL_PRODUCT (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, level3_id INTEGER NOT NULL, name TEXT NOT NULL, is_user_defined INTEGER NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS SHOPPING_ITEM (id TEXT NOT NULL PRIMARY KEY, productId INTEGER NOT NULL, quantity REAL NOT NULL, unit TEXT NOT NULL, brand TEXT, variant TEXT, condition TEXT, isChecked INTEGER NOT NULL DEFAULT 0, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS HISTORICAL_ITEM (id TEXT NOT NULL PRIMARY KEY, productId INTEGER NOT NULL, lastQuantity REAL NOT NULL, lastUnit TEXT NOT NULL, brand TEXT, variant TEXT, condition TEXT, purchasedAt INTEGER NOT NULL, purchaseCount INTEGER NOT NULL)")

                        db.execSQL("INSERT INTO TAXONOMY_LEVEL_1 (id, name, sortOrder) VALUES (1, 'Ortofrutta', 1)")
                        db.execSQL("INSERT INTO TAXONOMY_LEVEL_2 (id, level1_id, name, sortOrder) VALUES (2, 1, 'Frutta fresca', 1)")
                        db.execSQL("INSERT INTO TAXONOMY_LEVEL_3 (id, level2_id, name, sortOrder, is_user_defined) VALUES (3, 2, 'Mele', 1, 0)")
                        db.execSQL("INSERT INTO CANONICAL_PRODUCT (id, level3_id, name, is_user_defined) VALUES (10, 3, 'Mela Golden', 0)")
                        db.execSQL("INSERT INTO SHOPPING_ITEM (id, productId, quantity, unit, isChecked, createdAt, updatedAt) VALUES ('s1', 10, 2.0, 'KILOGRAM', 0, 100, 100)")
                        db.execSQL("INSERT INTO HISTORICAL_ITEM (id, productId, lastQuantity, lastUnit, purchasedAt, purchaseCount) VALUES ('h1', 10, 1.0, 'KILOGRAM', 200, 1)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val v6Db = helper.writableDatabase
        MIGRATION_6_7.migrate(v6Db)

        v6Db.query("SELECT id, productName, level3Id FROM SHOPPING_ITEM WHERE id = 's1'").use { c ->
            c.moveToFirst()
            assertEquals("s1", c.getString(0))
            assertEquals("Mela Golden", c.getString(1))
            assertEquals(true, c.isNull(2))
        }
        v6Db.query("SELECT id, productName FROM HISTORICAL_ITEM WHERE id = 'h1'").use { c ->
            c.moveToFirst()
            assertEquals("h1", c.getString(0))
            assertEquals("Mela Golden", c.getString(1))
        }
        v6Db.close()
        context.deleteDatabase(dbName)
    }
}
