package it.togo.app.domain.usecase

import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.UserAttribute
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.domain.model.RenameUserAttributeResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolveShoppingItemDuplicateUseCaseTest {

    private val pizza = CanonicalProduct(
        id = 10L,
        name = "Pizza Surgelata",
        level3Id = 44L,
        level3Name = "Pizze e focacce",
    )

    @Test
    fun `canSum accetta stessa unita e unita compatibili solo se entrambe positive`() {
        val repo = FakeShoppingListRepository()
        val useCase = ResolveShoppingItemDuplicateUseCase(repo)

        val literItem = ShoppingItem(id = "1", productId = 10L, quantity = 1.0, unit = StandardUnit.LITER)
        assertTrue(useCase.canSum(literItem, 2.0, StandardUnit.LITER))
        assertTrue(useCase.canSum(literItem, 500.0, StandardUnit.MILLILITER))
        assertFalse(useCase.canSum(literItem, 0.0, StandardUnit.LITER))
        assertFalse(useCase.canSum(literItem, 1.0, StandardUnit.PIECE))

        val noQtyItem = ShoppingItem(id = "2", productId = 10L, quantity = 0.0, unit = StandardUnit.PIECE)
        assertFalse(useCase.canSum(noQtyItem, 2.0, StandardUnit.PIECE))
        assertFalse(useCase.canSum(literItem.copy(isChecked = true), 1.0, StandardUnit.LITER))
    }

    @Test
    fun `findActiveDuplicate filtra marca e non sceglie fra piu righe compatibili`() = runTest {
        val repo = FakeShoppingListRepository()
        repo.items = listOf(
            ShoppingItem(id = "barilla", productId = pizza.id, quantity = 1.0, unit = StandardUnit.PIECE,
                brand = "Barilla", level3Id = pizza.level3Id),
            ShoppingItem(id = "buitoni", productId = pizza.id, quantity = 2.0, unit = StandardUnit.PIECE,
                brand = "Buitoni", level3Id = pizza.level3Id),
        )
        val useCase = ResolveShoppingItemDuplicateUseCase(repo)

        assertEquals("buitoni", useCase.findActiveDuplicate(pizza, "pizza", brand = "Buitoni")?.id)

        repo.items = repo.items + repo.items.last().copy(id = "buitoni-2")
        assertNull(useCase.findActiveDuplicate(pizza, "pizza", brand = "Buitoni"))
    }

    @Test
    fun `saveNew salva voce con brand e variant normalizzati e li registra`() = runTest {
        val repo = FakeShoppingListRepository()
        val attrRepo = FakeUserAttributeRepository()
        val useCase = ResolveShoppingItemDuplicateUseCase(repo, attrRepo)

        val result = useCase.saveNew(
            VoiceItemDraft(
                product = pizza,
                quantity = 2.0,
                unit = StandardUnit.PIECE,
                brand = "  buitoni ",
                variant = " margherita ",
                condition = "surgelato",
            ),
            nowMillis = 1234L,
        )

        assertEquals(DuplicateOutcomeAction.INSERTED, result.action)
        val saved = result.savedItem!!
        assertEquals(1, repo.inserted.size)
        assertEquals(2.0, saved.quantity, 0.001)
        assertEquals(StandardUnit.PIECE, saved.unit)
        assertEquals("Buitoni", saved.brand)
        assertEquals("Margherita", saved.variant)
        assertEquals("Surgelato", saved.condition)
        assertEquals("Pizza Surgelata", saved.productName)
        assertEquals(44L, saved.level3Id)
        assertEquals(1234L, saved.createdAt)
        assertTrue(attrRepo.remembered.contains(UserAttributeType.BRAND to "Buitoni"))
        assertTrue(attrRepo.remembered.contains(UserAttributeType.VARIANT to "Margherita"))
    }

    @Test
    fun `saveNew non fallisce se userAttributeRepository lancia eccezione`() = runTest {
        val repo = FakeShoppingListRepository()
        val failingAttrRepo = FakeUserAttributeRepository(throwOnRemember = true)
        val useCase = ResolveShoppingItemDuplicateUseCase(repo, failingAttrRepo)

        val result = useCase.saveNew(
            VoiceItemDraft(product = pizza, quantity = 1.0, unit = StandardUnit.PIECE, brand = "Barilla"),
        )

        assertEquals(DuplicateOutcomeAction.INSERTED, result.action)
        assertEquals(1, repo.inserted.size)
    }

    @Test
    fun `resolveDuplicate SUM converte unita compatibili e preserva attributi esistenti mancanti`() = runTest {
        val repo = FakeShoppingListRepository()
        val useCase = ResolveShoppingItemDuplicateUseCase(repo)
        val existing = ShoppingItem(
            id = "exist-1",
            productId = 10L,
            quantity = 500.0,
            unit = StandardUnit.GRAM,
            brand = "Barilla",
            variant = "Integrale",
            productName = "Pasta",
            level3Id = 20L,
        )

        val result = useCase.resolveDuplicate(
            existing = existing,
            draft = VoiceItemDraft(
                product = pizza.copy(id = 10L, name = "Pasta"),
                quantity = 1.0,
                unit = StandardUnit.KILOGRAM,
                brand = null,
                variant = null,
            ),
            option = ResolutionOption.SUM,
            nowMillis = 5555L,
        )

        assertEquals(DuplicateOutcomeAction.SUMMED, result.action)
        val updated = result.savedItem!!
        assertEquals("exist-1", updated.id)
        assertEquals(1500.0, updated.quantity, 0.001)
        assertEquals(StandardUnit.GRAM, updated.unit)
        assertEquals("Barilla", updated.brand)
        assertEquals("Integrale", updated.variant)
        assertEquals(5555L, updated.updatedAt)
        assertEquals(1, repo.updated.size)
        assertEquals(0, repo.inserted.size)
    }

    @Test
    fun `resolveDuplicate SUM con unita incompatibili rifiuta la somma senza scrivere su DB`() = runTest {
        val repo = FakeShoppingListRepository()
        val useCase = ResolveShoppingItemDuplicateUseCase(repo)
        val existing = ShoppingItem(id = "exist-2", productId = 10L, quantity = 1.0, unit = StandardUnit.LITER)

        val result = useCase.resolveDuplicate(
            existing = existing,
            draft = VoiceItemDraft(product = pizza, quantity = 2.0, unit = StandardUnit.PIECE),
            option = ResolutionOption.SUM,
        )

        assertEquals(DuplicateOutcomeAction.INCOMPATIBLE_SUM, result.action)
        assertNull(result.savedItem)
        assertEquals(0, repo.updated.size)
        assertEquals(0, repo.inserted.size)
    }

    @Test
    fun `resolveDuplicate REPLACE sostituisce quantita unita e attributi sullo stesso id`() = runTest {
        val repo = FakeShoppingListRepository()
        val useCase = ResolveShoppingItemDuplicateUseCase(repo)
        val existing = ShoppingItem(
            id = "exist-3",
            productId = 10L,
            quantity = 1.0,
            unit = StandardUnit.PACKAGE,
            brand = "Vecchia",
        )

        val result = useCase.resolveDuplicate(
            existing = existing,
            draft = VoiceItemDraft(
                product = pizza,
                quantity = 2.0,
                unit = StandardUnit.PIECE,
                brand = "Buitoni",
            ),
            option = ResolutionOption.REPLACE,
        )

        assertEquals(DuplicateOutcomeAction.REPLACED, result.action)
        val updated = result.savedItem!!
        assertEquals("exist-3", updated.id)
        assertEquals(2.0, updated.quantity, 0.001)
        assertEquals(StandardUnit.PIECE, updated.unit)
        assertEquals("Buitoni", updated.brand)
        assertEquals(1, repo.updated.size)
    }

    @Test
    fun `resolveDuplicate SEPARATE inserisce nuova voce senza modificare quella esistente`() = runTest {
        val repo = FakeShoppingListRepository()
        val useCase = ResolveShoppingItemDuplicateUseCase(repo)
        val existing = ShoppingItem(id = "exist-4", productId = 10L, quantity = 1.0, unit = StandardUnit.PIECE)

        val result = useCase.resolveDuplicate(
            existing = existing,
            draft = VoiceItemDraft(product = pizza, quantity = 2.0, unit = StandardUnit.PIECE),
            option = ResolutionOption.SEPARATE,
        )

        assertEquals(DuplicateOutcomeAction.SEPARATED, result.action)
        assertNotNull(result.savedItem)
        assertNotEquals("exist-4", result.savedItem!!.id)
        assertEquals(1, repo.inserted.size)
        assertEquals(0, repo.updated.size)
    }

    @Test
    fun `resolveDuplicate CANCEL non effettua nessuna scrittura`() = runTest {
        val repo = FakeShoppingListRepository()
        val useCase = ResolveShoppingItemDuplicateUseCase(repo)
        val existing = ShoppingItem(id = "exist-5", productId = 10L, quantity = 1.0, unit = StandardUnit.PIECE)

        val result = useCase.resolveDuplicate(
            existing = existing,
            draft = VoiceItemDraft(product = pizza, quantity = 2.0, unit = StandardUnit.PIECE),
            option = ResolutionOption.CANCEL,
        )

        assertEquals(DuplicateOutcomeAction.CANCELLED, result.action)
        assertNull(result.savedItem)
        assertEquals(0, repo.inserted.size)
        assertEquals(0, repo.updated.size)
    }

    private class FakeShoppingListRepository : ShoppingListRepository {
        val inserted = mutableListOf<ShoppingItem>()
        val updated = mutableListOf<ShoppingItem>()
        var items: List<ShoppingItem> = emptyList()

        override fun getAllItems(): Flow<List<ShoppingItem>> = flowOf(items)
        override fun getActiveItems(): Flow<List<ShoppingItem>> = flowOf(emptyList())
        override fun getCheckedItems(): Flow<List<ShoppingItem>> = flowOf(emptyList())
        override suspend fun insert(item: ShoppingItem) { inserted += item }
        override suspend fun update(item: ShoppingItem) { updated += item }
        override suspend fun delete(itemId: String) = Unit
        override suspend fun getByProductId(productId: Long): ShoppingItem? = null
        override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
    }

    private class FakeUserAttributeRepository(
        private val throwOnRemember: Boolean = false,
    ) : UserAttributeRepository {
        val remembered = mutableListOf<Pair<UserAttributeType, String>>()

        override fun observe(type: UserAttributeType): Flow<List<UserAttribute>> = flowOf(emptyList())
        override suspend fun remember(type: UserAttributeType, rawValue: String) {
            if (throwOnRemember) error("boom")
            remembered += type to rawValue
        }

        override suspend fun rename(id: Long, type: UserAttributeType, rawValue: String): RenameUserAttributeResult =
            RenameUserAttributeResult.Invalid

        override suspend fun delete(id: Long): Boolean = false
    }
}
