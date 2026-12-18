package it.togo.app.domain.usecase

import io.mockk.every
import io.mockk.mockk
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.repository.CatalogRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ResolveVoiceUserProductTest {
    @Test
    fun `il prodotto utente esatto prevale sui risultati per prefisso`() = runTest {
        val product = CanonicalProduct(99, "Fagiolini", 100, isUserDefined = true)
        val catalog = mockk<CatalogRepository>()
        every { catalog.search("fagiolini") } returns flowOf(
            listOf(CanonicalProduct(1, "Fagiolini surgelati", 200), product),
        )
        val result = ResolveVoiceProductUseCase(catalog)(ParsedCommand(productName = "fagiolini"))
        assertEquals(listOf(product), result.products)
    }
}
