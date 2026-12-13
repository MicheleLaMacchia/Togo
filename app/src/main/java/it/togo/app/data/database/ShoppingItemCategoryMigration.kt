package it.togo.app.data.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migrazione 6→7: aggiunge l'override di categoria (`level3Id`) su
 * `SHOPPING_ITEM` e lo snapshot del nome prodotto (`productName`) su
 * `SHOPPING_ITEM` e `HISTORICAL_ITEM`.
 *
 * Non distruttiva: preserva tutte le voci utente, il catalogo e le regole.
 * Esegue il backfill di `productName` dalle righe ancora presenti in catalogo.
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE SHOPPING_ITEM ADD COLUMN productName TEXT")
        db.execSQL("ALTER TABLE SHOPPING_ITEM ADD COLUMN level3Id INTEGER")
        db.execSQL("ALTER TABLE HISTORICAL_ITEM ADD COLUMN productName TEXT")

        db.execSQL(
            "UPDATE SHOPPING_ITEM SET " +
                "productName = (SELECT name FROM CANONICAL_PRODUCT WHERE id = SHOPPING_ITEM.productId)"
        )
        db.execSQL(
            "UPDATE HISTORICAL_ITEM SET " +
                "productName = (SELECT name FROM CANONICAL_PRODUCT WHERE id = HISTORICAL_ITEM.productId)"
        )
    }
}
