package it.togo.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoricalItemCategoryTest {
    @Test
    fun `categoria conservata nella conversione e dopo un acquisto`() {
        val item = HistoricalItem(productId = 1, lastQuantity = 1.0, lastUnit = StandardUnit.PIECE, level3Id = 42)
        assertEquals(42L, item.toEntity().toDomain().level3Id)
        assertEquals(42L, item.increment(2.0, StandardUnit.PIECE).level3Id)
    }
}
