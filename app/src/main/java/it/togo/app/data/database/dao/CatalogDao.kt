package it.togo.app.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import it.togo.app.data.database.CatalogQueries
import it.togo.app.data.database.entity.CanonicalProductEntity
import it.togo.app.data.database.entity.CanonicalProductRow
import it.togo.app.data.database.entity.TaxonomyLevel1Entity
import it.togo.app.data.database.entity.TaxonomyLevel2Entity
import it.togo.app.data.database.entity.TaxonomyLevel3Entity
import it.togo.app.data.database.entity.TaxonomyLevel3PathRow
import it.togo.app.data.database.entity.SynonymEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {

    /**
     * La query deve arrivare già normalizzata ed escapata ([CatalogQueries]):
     * minuscole + accent-fold, e senza jolly LIKE non letterali.
     * Query vuota (dopo normalizzazione) => nessun risultato per il guard `:query != ''`.
     */
    @Query(CatalogQueries.SEARCH)
    fun search(query: String): Flow<List<CanonicalProductRow>>

    /**
     * Tutti i Livelli 3 con percorso tassonomico e numero di prodotti.
     *
     * Il filtro testuale è fatto in Kotlin (`CatalogQueries.normalize`) perché
     * SQLite `LIKE` non fa accent-fold: la tassonomia è composta da poche
     * decine di righe, quindi il costo è trascurabile e "caffe" trova "Caffè".
     * La query resta un Flow: le categorie create dall'utente compaiono subito.
     */
    @Query(
        """
        SELECT t3.id AS id,
               t3.name AS name,
               t2.name AS level2Name,
               t1.name AS level1Name,
               (SELECT COUNT(*) FROM CANONICAL_PRODUCT cp WHERE cp.level3_id = t3.id) AS productCount
        FROM TAXONOMY_LEVEL_3 t3
        JOIN TAXONOMY_LEVEL_2 t2 ON t2.id = t3.level2_id
        JOIN TAXONOMY_LEVEL_1 t1 ON t1.id = t2.level1_id
        ORDER BY t1.sortOrder, t2.sortOrder, t3.sortOrder
        """
    )
    fun getLevel3WithPath(): Flow<List<TaxonomyLevel3PathRow>>

    @Query(
        """
        SELECT cp.*,
               t3.name AS level3Name,
               t2.name AS level2Name,
               t2.id AS level2Id,
               t1.name AS level1Name,
               t1.id AS level1Id
        FROM CANONICAL_PRODUCT cp
        LEFT JOIN TAXONOMY_LEVEL_3 t3 ON cp.level3_id = t3.id
        LEFT JOIN TAXONOMY_LEVEL_2 t2 ON t3.level2_id = t2.id
        LEFT JOIN TAXONOMY_LEVEL_1 t1 ON t2.level1_id = t1.id
        WHERE cp.id = :id
        LIMIT 1
        """
    )
    suspend fun getById(id: Long): CanonicalProductRow?

    /**
     * Match esatto sul sinonimo già normalizzato (minuscolo + accent-fold).
     * `DISTINCT` evita duplicati se lo stesso termine è ripetuto per prodotto;
     * il chiamante deve trattare più prodotti distinti come non risolvibili.
     */
    @Query(
        """
        SELECT DISTINCT cp.*,
               t3.name AS level3Name,
               t2.name AS level2Name,
               t2.id AS level2Id,
               t1.name AS level1Name,
               t1.id AS level1Id
        FROM CANONICAL_PRODUCT cp
        JOIN SYNONYM s ON s.product_id = cp.id
        LEFT JOIN TAXONOMY_LEVEL_3 t3 ON cp.level3_id = t3.id
        LEFT JOIN TAXONOMY_LEVEL_2 t2 ON t3.level2_id = t2.id
        LEFT JOIN TAXONOMY_LEVEL_1 t1 ON t2.level1_id = t1.id
        WHERE s.term = :term
        LIMIT 2
        """
    )
    suspend fun getByExactSynonym(term: String): List<CanonicalProductRow>

    @Query("SELECT * FROM TAXONOMY_LEVEL_1 ORDER BY sortOrder")
    fun getLevel1(): Flow<List<TaxonomyLevel1Entity>>

    @Query("SELECT * FROM TAXONOMY_LEVEL_2 ORDER BY sortOrder")
    fun getLevel2(): Flow<List<TaxonomyLevel2Entity>>

    @Query("SELECT * FROM TAXONOMY_LEVEL_3 ORDER BY sortOrder")
    fun getLevel3(): Flow<List<TaxonomyLevel3Entity>>

    @Query("SELECT * FROM TAXONOMY_LEVEL_2 WHERE level1_id = :level1Id ORDER BY sortOrder")
    fun getLevel2ByLevel1(level1Id: Long): Flow<List<TaxonomyLevel2Entity>>

    @Query("SELECT * FROM TAXONOMY_LEVEL_3 WHERE level2_id = :level2Id ORDER BY sortOrder")
    fun getLevel3ByLevel2(level2Id: Long): Flow<List<TaxonomyLevel3Entity>>

    /**
     * Prodotti canonici di un Livello 3, ordinati per nome.
     * Usato dal controllo duplicati applicativo (Story 7.1).
     */
    @Query(
        """
        SELECT cp.*,
               t3.name AS level3Name,
               t2.name AS level2Name,
               t2.id AS level2Id,
               t1.name AS level1Name,
               t1.id AS level1Id
        FROM CANONICAL_PRODUCT cp
        LEFT JOIN TAXONOMY_LEVEL_3 t3 ON cp.level3_id = t3.id
        LEFT JOIN TAXONOMY_LEVEL_2 t2 ON t3.level2_id = t2.id
        LEFT JOIN TAXONOMY_LEVEL_1 t1 ON t2.level1_id = t1.id
        WHERE cp.level3_id = :level3Id
        ORDER BY cp.name
        """
    )
    suspend fun getByLevel3(level3Id: Long): List<CanonicalProductRow>

    /**
     * Tutti i prodotti canonici con il rispettivo percorso tassonomico L1/L2/L3.
     * Usato dal motore offline di suggerimento categoria per evitare query N+1.
     */
    @Query(
        """
        SELECT cp.*,
               t3.name AS level3Name,
               t2.name AS level2Name,
               t2.id AS level2Id,
               t1.name AS level1Name,
               t1.id AS level1Id
        FROM CANONICAL_PRODUCT cp
        LEFT JOIN TAXONOMY_LEVEL_3 t3 ON cp.level3_id = t3.id
        LEFT JOIN TAXONOMY_LEVEL_2 t2 ON t3.level2_id = t2.id
        LEFT JOIN TAXONOMY_LEVEL_1 t1 ON t2.level1_id = t1.id
        ORDER BY cp.is_user_defined, cp.name COLLATE NOCASE
        """
    )
    suspend fun getAllWithTaxonomy(): List<CanonicalProductRow>

    /**
     * Tutti i sinonimi del catalogo in una singola lettura.
     */
    @Query("SELECT * FROM SYNONYM ORDER BY product_id, id")
    suspend fun getAllSynonyms(): List<SynonymEntity>

    /**
     * Inserisce un prodotto canonico. Con `id = 0` Room usa NULL e SQLite
     * assegna il rowid (`autoGenerate`). Nessun conflitto UNIQUE sul nome:
     * l'avviso di duplicato è applicativo e consente di procedere.
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProduct(entity: CanonicalProductEntity): Long

    @Query("SELECT MAX(value) FROM (SELECT COALESCE(MAX(id), 0) AS value FROM CANONICAL_PRODUCT UNION ALL SELECT COALESCE(MAX(productId), 0) FROM SHOPPING_ITEM UNION ALL SELECT COALESCE(MAX(productId), 0) FROM HISTORICAL_ITEM UNION ALL SELECT COALESCE(MAX(productId), 0) FROM LEARNED_RULE)")
    suspend fun maxReferencedProductId(): Long

    @androidx.room.Transaction
    suspend fun insertProductWithStableId(entity: CanonicalProductEntity): Long =
        insertProduct(entity.copy(id = maxReferencedProductId() + 1))

    /**
     * Prodotti canonici creati dall'utente (`is_user_defined = 1`), con il
     * percorso tassonomico. Alimenta la sezione "I miei prodotti" delle
     * Impostazioni.
     */
    @Query(
        """
        SELECT cp.*,
               t3.name AS level3Name,
               t2.name AS level2Name,
               t2.id AS level2Id,
               t1.name AS level1Name,
               t1.id AS level1Id
        FROM CANONICAL_PRODUCT cp
        JOIN TAXONOMY_LEVEL_3 t3 ON cp.level3_id = t3.id
        JOIN TAXONOMY_LEVEL_2 t2 ON t3.level2_id = t2.id
        JOIN TAXONOMY_LEVEL_1 t1 ON t2.level1_id = t1.id
        WHERE cp.is_user_defined = 1
        ORDER BY cp.name COLLATE NOCASE
        """
    )
    fun getUserDefinedProducts(): Flow<List<CanonicalProductRow>>

    /**
     * Rinomina/sposta un prodotto SOLO se è user-defined. Il guard su
     * `is_user_defined` impedisce di modificare il catalogo preinstallato.
     * Ritorna il numero di righe aggiornate (0 = prodotto non trovato o default).
     */
    @Query(
        "UPDATE CANONICAL_PRODUCT SET name = :name, level3_id = :level3Id " +
            "WHERE id = :id AND is_user_defined = 1"
    )
    suspend fun updateUserProduct(id: Long, name: String, level3Id: Long): Int

    /** Elimina le regole apprese legate a un prodotto specifico. */
    @Query("DELETE FROM LEARNED_RULE WHERE productId = :productId")
    suspend fun deleteLearnedRulesForProduct(productId: Long): Int

    /** Elimina un prodotto SOLO se è user-defined. */
    @Query("DELETE FROM CANONICAL_PRODUCT WHERE id = :id AND is_user_defined = 1")
    suspend fun deleteUserProduct(id: Long): Int

    /** Salva lo snapshot su voci attive/spuntate prima di eliminare il prodotto. */
    @Query(
        "UPDATE SHOPPING_ITEM SET " +
            "productName = COALESCE(productName, :name), " +
            "level3Id = COALESCE(level3Id, :level3Id) " +
            "WHERE productId = :productId"
    )
    suspend fun snapshotShoppingItemsForProduct(productId: Long, name: String, level3Id: Long)

    /** Salva nome e categoria nello storico prima di eliminare il prodotto. */
    @Query(
        "UPDATE HISTORICAL_ITEM SET " +
            "productName = COALESCE(productName, :name), " +
            "level3Id = COALESCE(level3Id, :level3Id) " +
            "WHERE productId = :productId"
    )
    suspend fun snapshotHistoricalItemsForProduct(productId: Long, name: String, level3Id: Long)

    /** Rimuove i sinonimi di un prodotto (usato a rinomina/eliminazione). */
    @Query("DELETE FROM SYNONYM WHERE product_id = :productId")
    suspend fun deleteSynonymsForProduct(productId: Long)

    /** Osserva le categorie di Livello 3 definite dall'utente in ordine alfabetico. */
    @Query("SELECT * FROM TAXONOMY_LEVEL_3 WHERE is_user_defined = 1 ORDER BY name COLLATE NOCASE")
    fun observeUserLevel3(): Flow<List<TaxonomyLevel3Entity>>

    @Query("SELECT * FROM TAXONOMY_LEVEL_3 WHERE id = :id LIMIT 1")
    suspend fun getLevel3ById(id: Long): TaxonomyLevel3Entity?

    @Query(
        "SELECT * FROM TAXONOMY_LEVEL_3 " +
            "WHERE level2_id = :level2Id AND LOWER(name) = LOWER(:name) AND id != :excludeId LIMIT 1"
    )
    suspend fun findDuplicateLevel3(level2Id: Long, name: String, excludeId: Long): TaxonomyLevel3Entity?

    @Query("UPDATE TAXONOMY_LEVEL_3 SET name = :name WHERE id = :id AND is_user_defined = 1")
    suspend fun updateUserLevel3Name(id: Long, name: String): Int

    @Query("SELECT * FROM CANONICAL_PRODUCT WHERE level3_id = :level3Id")
    suspend fun getProductsInLevel3(level3Id: Long): List<CanonicalProductEntity>

    @Query(
        "UPDATE SHOPPING_ITEM SET level3Id = :fallbackLevel3Id " +
            "WHERE level3Id = :oldLevel3Id"
    )
    suspend fun remapShoppingItemsLevel3(oldLevel3Id: Long, fallbackLevel3Id: Long)

    @Query("UPDATE HISTORICAL_ITEM SET level3Id = :fallbackLevel3Id WHERE level3Id = :oldLevel3Id")
    suspend fun remapHistoricalItemsLevel3(oldLevel3Id: Long, fallbackLevel3Id: Long)

    @Query("UPDATE SHOPPING_ITEM SET level3Id = NULL WHERE level3Id = :oldLevel3Id")
    suspend fun clearShoppingItemsLevel3(oldLevel3Id: Long)

    @Query("UPDATE HISTORICAL_ITEM SET level3Id = NULL WHERE level3Id = :oldLevel3Id")
    suspend fun clearHistoricalItemsLevel3(oldLevel3Id: Long)

    @Query("DELETE FROM LEARNED_RULE WHERE level3Id = :level3Id")
    suspend fun deleteLearnedRulesForLevel3(level3Id: Long): Int

    @Query("DELETE FROM TAXONOMY_LEVEL_3 WHERE id = :id AND is_user_defined = 1")
    suspend fun deleteUserLevel3ById(id: Long): Int

    @Query("SELECT id FROM TAXONOMY_LEVEL_3 WHERE LOWER(name) = 'alimentari da classificare' LIMIT 1")
    suspend fun getFallbackLevel3Id(): Long?

    @androidx.room.Transaction
    suspend fun deleteUserProductAtomic(
        productId: Long,
        productName: String,
        level3Id: Long,
    ): Boolean {
        snapshotShoppingItemsForProduct(productId, productName, level3Id)
        snapshotHistoricalItemsForProduct(productId, productName, level3Id)
        deleteLearnedRulesForProduct(productId)
        deleteSynonymsForProduct(productId)
        return deleteUserProduct(productId) > 0
    }

    @androidx.room.Transaction
    suspend fun deleteUserLevel3WithCleanup(
        level3Id: Long,
        deleteProducts: Boolean,
    ): it.togo.app.domain.model.DeleteUserLevel3Result {
        val existing = getLevel3ById(level3Id) ?: return it.togo.app.domain.model.DeleteUserLevel3Result.NotDeletable
        if (!existing.isUserDefined) return it.togo.app.domain.model.DeleteUserLevel3Result.NotDeletable
        val products = getProductsInLevel3(level3Id)
        if (products.any { !it.isUserDefined }) {
            return it.togo.app.domain.model.DeleteUserLevel3Result.InUse(products.size)
        }
        if (products.isNotEmpty() && !deleteProducts) {
            return it.togo.app.domain.model.DeleteUserLevel3Result.InUse(products.size)
        }
        val fallbackL3Id = getFallbackLevel3Id()
        for (product in products) {
            snapshotShoppingItemsForProduct(
                productId = product.id,
                name = product.name,
                level3Id = fallbackL3Id ?: product.level3Id,
            )
            snapshotHistoricalItemsForProduct(product.id, product.name, fallbackL3Id ?: product.level3Id)
            deleteLearnedRulesForProduct(product.id)
            deleteSynonymsForProduct(product.id)
            deleteUserProduct(product.id)
        }
        if (fallbackL3Id != null) {
            remapShoppingItemsLevel3(level3Id, fallbackL3Id)
            remapHistoricalItemsLevel3(level3Id, fallbackL3Id)
        } else {
            clearShoppingItemsLevel3(level3Id)
            clearHistoricalItemsLevel3(level3Id)
        }
        deleteLearnedRulesForLevel3(level3Id)
        return if (deleteUserLevel3ById(level3Id) > 0) {
            it.togo.app.domain.model.DeleteUserLevel3Result.Deleted
        } else {
            it.togo.app.domain.model.DeleteUserLevel3Result.NotDeletable
        }
    }

    /**
     * Inserisce un sinonimo (termine già normalizzato) per un prodotto.
     * Usato alla creazione di un prodotto user-defined per rendere il nome
     * accent-fold ricercabile: `SEARCH` normalizza solo la query, quindi
     * senza sinonimo "Caffè" non sarebbe trovato digitando "caffe".
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSynonym(entity: SynonymEntity): Long

    /**
     * Prossimo `sortOrder` libero nello stesso Livello 2: il nuovo Livello 3
     * viene inserito in fondo alla categoria. Calcolo in due statement
     * (max + insert), non transazionale: rischio di race trascurabile
     * (utente singolo + guardia nel ViewModel).
     */
    @Query("SELECT COALESCE(MAX(sortOrder), 0) + 1 FROM TAXONOMY_LEVEL_3 WHERE level2_id = :level2Id")
    suspend fun nextLevel3SortOrder(level2Id: Long): Int

    /**
     * Inserisce un Livello 3. Con `id = 0` Room usa NULL e SQLite assegna il
     * rowid (`autoGenerate`). Nessun conflitto UNIQUE sul nome: l'avviso di
     * duplicato è applicativo e consente di procedere.
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLevel3(entity: TaxonomyLevel3Entity): Long
}
