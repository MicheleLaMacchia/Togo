package it.togo.app.data.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import it.togo.app.data.database.TogoDatabase
import it.togo.app.data.database.dao.CatalogDao
import it.togo.app.domain.model.StandardUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Test del percorso di produzione (DAO Room + repository) per i prodotti
 * user-defined della Story 7.1.
 *
 * Copre ciò che i fake non possono dimostrare: persistenza di
 * `is_user_defined`, scoping per Livello 3 e ricercabilità immediata del
 * nome, inclusi i nomi accentati.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomCatalogRepositoryUserProductTest {

    @get:Rule
    var instantExecutorRule = InstantTaskExecutorRule()

    private lateinit var db: TogoDatabase
    private lateinit var dao: CatalogDao
    private lateinit var repository: RoomCatalogRepository

    private val level3Bevande = 12L
    private val level3Cereali = 13L

    @Before
    fun setup() {
        stopKoin()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, TogoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.catalogDao()
        repository = RoomCatalogRepository(dao)
        insertTaxonomy()
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) {
            db.close()
        }
    }

    private fun insertTaxonomy() {
        val writable = db.openHelper.writableDatabase
        writable.execSQL(
            "INSERT INTO TAXONOMY_LEVEL_1 (id, name, sortOrder) VALUES (1, 'Alimentari', 1)"
        )
        writable.execSQL(
            "INSERT INTO TAXONOMY_LEVEL_2 (id, level1_id, name, sortOrder) VALUES (21, 1, 'Bevande', 1)"
        )
        writable.execSQL(
            "INSERT INTO TAXONOMY_LEVEL_2 (id, level1_id, name, sortOrder) VALUES (22, 1, 'Cereali', 2)"
        )
        writable.execSQL(
            "INSERT INTO TAXONOMY_LEVEL_3 (id, level2_id, name, sortOrder, is_user_defined) " +
                "VALUES (12, 21, 'Bevande vegetali', 1, 0)"
        )
        writable.execSQL(
            "INSERT INTO TAXONOMY_LEVEL_3 (id, level2_id, name, sortOrder, is_user_defined) " +
                "VALUES (13, 22, 'Cereali da colazione', 1, 0)"
        )
    }

    @Test
    fun `insertProduct persiste user-defined, normalizza il nome e rispetta il L3`() = runBlocking {
        val created = repository.insertProduct("  Latte di avena bio  ", level3Bevande)

        assertTrue("Room deve assegnare un id > 0", created.id > 0L)
        assertEquals("Latte di avena bio", created.name)
        assertEquals(level3Bevande, created.level3Id)
        assertTrue(created.isUserDefined)

        val loaded = repository.getById(created.id)
        assertNotNull(loaded)
        assertTrue(loaded!!.isUserDefined)
        assertEquals("Latte di avena bio", loaded.name)
        assertEquals("Bevande vegetali", loaded.level3Name)
        assertEquals("Bevande", loaded.level2Name)
        assertEquals("Alimentari", loaded.level1Name)
        assertTrue(loaded.compatibleUnits.contains(StandardUnit.LITER))

        val inCategory = repository.getByLevel3(level3Bevande)
        assertTrue(inCategory.any { it.id == created.id })
        assertTrue(
            "Il prodotto non deve comparire in un altro Livello 3",
            repository.getByLevel3(level3Cereali).none { it.id == created.id },
        )
    }

    @Test
    fun `la ricerca al plurale trova il prodotto singolare`() = runBlocking {
        val banana = repository.insertProduct("Banana", level3Bevande)
        assertTrue(repository.search("banane").first().any { it.id == banana.id })
    }

    @Test
    fun `prodotto appena creato e subito trovabile dalla ricerca`() = runBlocking {
        val created = repository.insertProduct("Latte di avena bio", level3Bevande)

        val results = repository.search("latte di avena").first()
        val result = results.first { it.id == created.id }
        assertEquals("Bevande vegetali", result.level3Name)
        assertTrue(result.compatibleUnits.contains(StandardUnit.LITER))
    }

    @Test
    fun `nome accentato e trovabile con query senza accenti`() = runBlocking {
        // Regresione: SEARCH normalizza solo la query e confronta il nome
        // grezzo, quindi serve il sinonimo accent-fold scritto in insertProduct.
        val created = repository.insertProduct("Caffè d'orzo", level3Bevande)

        assertTrue(
            "La ricerca 'caffe' deve trovare 'Caffè d'orzo'",
            repository.search("caffe").first().any { it.id == created.id },
        )
        assertTrue(
            "La ricerca accentata deve trovare lo stesso prodotto",
            repository.search("caffè").first().any { it.id == created.id },
        )
    }

    @Test
    fun `due prodotti con lo stesso nome nello stesso L3 restano entrambi`() = runBlocking {
        // Nessun vincolo UNIQUE: l'override "Procedi" del dialog deve funzionare.
        val first = repository.insertProduct("Latte di avena", level3Bevande)
        val second = repository.insertProduct("Latte di avena", level3Bevande)

        assertTrue(first.id > 0L)
        assertTrue(second.id > 0L)
        assertEquals(
            2,
            repository.getByLevel3(level3Bevande).count { it.name == "Latte di avena" },
        )
    }

    @Test
    fun `updateUserProduct cambia nome e categoria e rigenera il sinonimo`() = runBlocking {
        val created = repository.insertProduct("Latte di avena", level3Bevande)

        val updated = repository.updateUserProduct(
            id = created.id,
            name = "Bevanda di avena",
            level3Id = level3Cereali,
        )

        assertTrue(updated)
        val loaded = repository.getById(created.id)
        assertNotNull(loaded)
        assertEquals("Bevanda di avena", loaded!!.name)
        assertEquals(level3Cereali, loaded.level3Id)
        assertTrue(repository.getByLevel3(level3Cereali).any { it.id == created.id })
        assertTrue(
            "Il nuovo nome deve essere ricercabile",
            repository.search("bevanda di avena").first().any { it.id == created.id },
        )
        assertTrue(
            "Il vecchio sinonimo non deve più trovare il prodotto",
            repository.search("latte di avena").first().none { it.id == created.id },
        )
    }

    @Test
    fun `un prodotto nuovo non riutilizza un id ancora riferito dalla lista`() = runBlocking {
        val first = repository.insertProduct("Prodotto A", level3Bevande)
        val dbw = db.openHelper.writableDatabase
        dbw.execSQL("INSERT INTO SHOPPING_ITEM (id, productId, quantity, unit, isChecked, createdAt, updatedAt) VALUES ('voce', ?, 1, 'PIECE', 0, 1, 1)", arrayOf(first.id))
        assertTrue(repository.deleteUserProduct(first.id))
        val second = repository.insertProduct("Prodotto B", level3Bevande)
        assertTrue(second.id != first.id)
        val original = db.shoppingItemDao().getById("voce")
        assertEquals(first.id, original?.productId)
        assertEquals("Prodotto A", original?.productName)
    }

    @Test
    fun `deleteUserProduct elimina prodotto e sinonimi`() = runBlocking {
        val created = repository.insertProduct("Latte di avena", level3Bevande)

        assertTrue(repository.deleteUserProduct(created.id))

        assertNull(repository.getById(created.id))
        assertTrue(repository.search("latte di avena").first().isEmpty())
        assertFalse(repository.deleteUserProduct(created.id))
    }

    @Test
    fun `deleteUserProduct rimuove anche eventuali LEARNED_RULE collegate`() = runBlocking {
        val created = repository.insertProduct("Latte di avena bio", level3Bevande)
        db.learnedRulesDao().insert(
            it.togo.app.data.database.entity.LearnedRuleEntity(
                id = "rule-1",
                userExpression = "latte avena",
                productId = created.id,
                level3Id = level3Bevande,
                lastAppliedAt = 1_000L,
                isActive = true,
            )
        )

        assertTrue(repository.deleteUserProduct(created.id))

        assertNull(db.learnedRulesDao().getById("rule-1"))
    }

    @Test
    fun `observeUserLevel3 renameUserLevel3 e deleteUserLevel3 gestiscono duplicati e cleanup sicuro`() = runBlocking {
        val l3a = repository.insertLevel3("Latte fermentato", 21L)
        val l3b = repository.insertLevel3("Bevande special", 21L)

        val userCategories = repository.observeUserLevel3().first()
        assertEquals(listOf("Bevande special", "Latte fermentato"), userCategories.map { it.name })

        // Rinomina duplicata sotto lo stesso L2 -> Duplicate
        val dupResult = repository.renameUserLevel3(l3a.id, "bevande special")
        assertTrue(dupResult is it.togo.app.domain.model.RenameUserLevel3Result.Duplicate)

        // Rinomina valida
        val renamed = repository.renameUserLevel3(l3a.id, "  Kefir artigianale ")
        assertTrue(renamed is it.togo.app.domain.model.RenameUserLevel3Result.Renamed)
        assertEquals(
            "Kefir artigianale",
            (renamed as it.togo.app.domain.model.RenameUserLevel3Result.Renamed).level3.name,
        )

        // Categoria con prodotto collegato e voce in lista attiva: prima rifiuta senza conferma (InUse),
        // poi con deleteProducts=true salva snapshot, pulisce regole e cancella categoria.
        val linkedProduct = repository.insertProduct("Kefir biologico", l3a.id)
        db.shoppingItemDao().insert(
            it.togo.app.data.database.entity.ShoppingItemEntity(
                id = "item-1",
                productId = linkedProduct.id,
                quantity = 1.0,
                unit = StandardUnit.PIECE,
                isChecked = false,
                createdAt = 100L,
                updatedAt = 100L,
            )
        )
        db.historyDao().insert(
            it.togo.app.data.database.entity.HistoricalItemEntity(
                id = "history-l3",
                productId = linkedProduct.id,
                lastQuantity = 1.0,
                lastUnit = StandardUnit.PIECE,
                purchasedAt = 100L,
                purchaseCount = 1,
                productName = linkedProduct.name,
                level3Id = l3a.id,
            )
        )
        db.learnedRulesDao().insert(
            it.togo.app.data.database.entity.LearnedRuleEntity(
                id = "rule-l3",
                userExpression = "kefir",
                productId = linkedProduct.id,
                level3Id = l3a.id,
                lastAppliedAt = 200L,
                isActive = true,
            )
        )

        val inUseResult = repository.deleteUserLevel3(l3a.id, deleteProducts = false)
        assertTrue(inUseResult is it.togo.app.domain.model.DeleteUserLevel3Result.InUse)
        assertEquals(1, (inUseResult as it.togo.app.domain.model.DeleteUserLevel3Result.InUse).productCount)

        val deletedResult = repository.deleteUserLevel3(l3a.id, deleteProducts = true)
        assertTrue(deletedResult is it.togo.app.domain.model.DeleteUserLevel3Result.Deleted)
        assertNull(repository.getById(linkedProduct.id))
        assertNull(db.learnedRulesDao().getById("rule-l3"))
        assertTrue(repository.observeUserLevel3().first().none { it.id == l3a.id })
        assertTrue(repository.observeUserLevel3().first().any { it.id == l3b.id })
        val snapshotItem = db.shoppingItemDao().getById("item-1")
        assertNotNull(snapshotItem)
        assertEquals("Kefir biologico", snapshotItem!!.productName)
        assertTrue(snapshotItem.level3Id != l3a.id)
        val historicalItem = db.historyDao().getByProductId(linkedProduct.id)
        assertNotNull(historicalItem)
        assertTrue(historicalItem!!.level3Id != l3a.id)
    }

    @Test
    fun `getAllProducts e getSynonymsByProductId caricano prodotti e sinonimi in una lettura`() = runBlocking {
        val avena = repository.insertProduct("Latte d'Avena", level3Bevande)
        val farro = repository.insertProduct("Farro Bio", level3Cereali)

        val allProducts = repository.getAllProducts()
        assertEquals(2, allProducts.size)
        val loadedAvena = allProducts.first { it.id == avena.id }
        assertEquals("Bevande vegetali", loadedAvena.level3Name)
        assertEquals("Bevande", loadedAvena.level2Name)
        assertEquals("Alimentari", loadedAvena.level1Name)
        assertTrue(allProducts.any { it.id == farro.id && it.level3Name == "Cereali da colazione" })

        val synonyms = repository.getSynonymsByProductId()
        assertTrue(synonyms[avena.id].orEmpty().contains("latte d'avena"))
        assertTrue(synonyms[farro.id].orEmpty().contains("farro bio"))
    }
}
