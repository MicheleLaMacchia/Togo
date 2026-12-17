package it.togo.app.data.repository

import it.togo.app.data.database.CatalogQueries
import it.togo.app.data.database.dao.CatalogDao
import it.togo.app.data.database.entity.CanonicalProductEntity
import it.togo.app.data.database.entity.SynonymEntity
import it.togo.app.data.database.entity.TaxonomyLevel3Entity
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.catalog.ProductNameNormalizer
import it.togo.app.domain.catalog.TaxonomyAlphabeticalOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class RoomCatalogRepository(
    private val catalogDao: CatalogDao
) : CatalogRepository {

    override fun search(query: String): Flow<List<CanonicalProduct>> {
        // Normalizzazione accent-fold + escaping LIKE; query vuota => nessun risultato
        // (evita che una query vuota o con jolly LIKE restituisca l'intero catalogo).
        val normalized = CatalogQueries.escapeLike(CatalogQueries.normalize(query))
        if (normalized.isEmpty()) {
            return flowOf(emptyList())
        }
        val singulars = when {
            normalized.length < 4 || normalized.contains(' ') -> emptyList()
            normalized.endsWith("e") -> listOf(normalized.dropLast(1) + "a")
            normalized.endsWith("i") -> listOf(normalized.dropLast(1) + "o", normalized.dropLast(1) + "e")
            else -> emptyList()
        }
        if (singulars.isEmpty()) return catalogDao.search(normalized).map { rows -> rows.map { it.toDomain() } }
        val searches = (listOf(normalized) + singulars).map { catalogDao.search(it) }
        return combine(searches) { results ->
            results.flatMap { it }.distinctBy { it.id }
                .sortedBy { row ->
                    val name = CatalogQueries.normalize(row.name)
                    when {
                        name == normalized -> 0
                        singulars.any { name == it || name.startsWith("$it ") } -> 1
                        name.startsWith(normalized) -> 2
                        else -> 3
                    }
                }.map { it.toDomain() }
        }
    }

    override fun searchCategories(query: String): Flow<List<CatalogCategoryResult>> {
        // Il confronto è accent-fold in Kotlin: "caffe" deve trovare "Caffè".
        // La tassonomia ha poche decine di righe, quindi filtrare qui è
        // equivalente a una query SQL ma senza perdere gli accenti.
        val normalized = CatalogQueries.normalize(query)
        if (normalized.isEmpty()) {
            return flowOf(emptyList())
        }
        return catalogDao.getLevel3WithPath().map { rows ->
            rows.asSequence()
                .filter { it.productCount > 0 }
                .map { row -> row to CatalogQueries.normalize(row.name) }
                .filter { (_, name) -> name.contains(normalized) }
                // Anche i risultati categoria restano in ordine alfabetico per percorso.
                .sortedWith(
                    compareBy<Pair<it.togo.app.data.database.entity.TaxonomyLevel3PathRow, String>> {
                        ProductNameNormalizer.normalize(
                            listOfNotNull(it.first.level1Name, it.first.level2Name, it.first.name)
                                .joinToString(" "),
                        )
                    }
                        .thenBy { it.first.name },
                )
                .map { (row, _) -> row.toCategoryResult() }
                .toList()
        }
    }

    override suspend fun getById(id: Long): CanonicalProduct? =
        withContext(Dispatchers.IO) {
            catalogDao.getById(id)?.toDomain()
        }

    override suspend fun getByExactSynonym(term: String): CanonicalProduct? {
        val normalized = CatalogQueries.normalize(term)
        if (normalized.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            catalogDao.getByExactSynonym(normalized)
                .singleOrNull()
                ?.toDomain()
        }
    }

    override suspend fun getByLevel3(level3Id: Long): List<CanonicalProduct> =
        withContext(Dispatchers.IO) {
            catalogDao.getByLevel3(level3Id).map { it.toDomain() }
        }

    override suspend fun getAllProducts(): List<CanonicalProduct> =
        withContext(Dispatchers.IO) {
            catalogDao.getAllWithTaxonomy().map { it.toDomain() }
        }

    override suspend fun getSynonymsByProductId(): Map<Long, List<String>> =
        withContext(Dispatchers.IO) {
            catalogDao.getAllSynonyms().groupBy(
                keySelector = { it.productId },
                valueTransform = { it.term },
            )
        }

    override suspend fun insertProduct(name: String, level3Id: Long): CanonicalProduct =
        withContext(Dispatchers.IO) {
            val trimmed = name.trim()
            val entity = CanonicalProductEntity(
                id = 0,
                level3Id = level3Id,
                name = trimmed,
                isUserDefined = true,
            )
            val id = catalogDao.insertProductWithStableId(entity)

            // La ricerca (`CatalogQueries.SEARCH`) normalizza solo la query e
            // confronta il nome grezzo: senza questo sinonimo accent-fold un
            // prodotto come "Caffè" non sarebbe trovato digitando "caffe".
            val folded = CatalogQueries.normalize(trimmed)
            if (folded.isNotEmpty()) {
                catalogDao.insertSynonym(
                    SynonymEntity(id = 0, productId = id, term = folded)
                )
            }

            // Rilegge il prodotto con la tassonomia: così il dominio riceve
            // i nomi di L1/L2/L3 e può assegnare le unità compatibili anche
            // per i prodotti appena creati dall'utente.
            catalogDao.getById(id)?.toDomain()
                ?: entity.copy(id = id).toDomain()
        }

    override fun getUserProducts(): Flow<List<CanonicalProduct>> =
        catalogDao.getUserDefinedProducts().map { rows ->
            rows.map { it.toDomain() }
        }

    override suspend fun updateUserProduct(
        id: Long,
        name: String,
        level3Id: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext false

        val updated = catalogDao.updateUserProduct(id, trimmed, level3Id) > 0
        if (updated) {
            // Il sinonimo accent-fold seguiva il vecchio nome: va rigenerato,
            // altrimenti "caffe" continuerebbe a trovare il nome precedente.
            catalogDao.deleteSynonymsForProduct(id)
            val folded = CatalogQueries.normalize(trimmed)
            if (folded.isNotEmpty()) {
                catalogDao.insertSynonym(
                    SynonymEntity(id = 0, productId = id, term = folded)
                )
            }
        }
        updated
    }

    override suspend fun deleteUserProduct(id: Long): Boolean =
        withContext(Dispatchers.IO) {
            val product = catalogDao.getById(id)
            if (product != null && product.isUserDefined) {
                catalogDao.deleteUserProductAtomic(
                    productId = id,
                    productName = product.name,
                    level3Id = product.level3Id,
                )
            } else {
                false
            }
        }

    override suspend fun getLevel3ByLevel2(level2Id: Long): List<TaxonomyLevel.Level3> =
        withContext(Dispatchers.IO) {
            catalogDao.getLevel3ByLevel2(level2Id).first().map { it.toDomain() }
                .sortedWith(TaxonomyAlphabeticalOrder.comparator { it.name })
        }

    override suspend fun insertLevel3(name: String, level2Id: Long): TaxonomyLevel.Level3 =
        withContext(Dispatchers.IO) {
            val trimmed = name.trim()
            val sortOrder = catalogDao.nextLevel3SortOrder(level2Id)
            val entity = TaxonomyLevel3Entity(
                id = 0,
                level2Id = level2Id,
                name = trimmed,
                sortOrder = sortOrder,
                isUserDefined = true,
            )
            val id = catalogDao.insertLevel3(entity)
            entity.copy(id = id).toDomain()
        }

    override fun observeUserLevel3(): Flow<List<TaxonomyLevel.Level3>> =
        catalogDao.observeUserLevel3().map { list ->
            list.map { it.toDomain() }
                .sortedWith(TaxonomyAlphabeticalOrder.comparator { it.name })
        }

    override suspend fun renameUserLevel3(
        id: Long,
        newName: String,
    ): it.togo.app.domain.model.RenameUserLevel3Result = withContext(Dispatchers.IO) {
        val trimmed = newName.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isEmpty()) {
            return@withContext it.togo.app.domain.model.RenameUserLevel3Result.Invalid
        }
        val existing = catalogDao.getLevel3ById(id)
            ?: return@withContext it.togo.app.domain.model.RenameUserLevel3Result.Invalid
        if (!existing.isUserDefined) {
            return@withContext it.togo.app.domain.model.RenameUserLevel3Result.Invalid
        }
        val duplicate = catalogDao.findDuplicateLevel3(existing.level2Id, trimmed, id)
        if (duplicate != null) {
            return@withContext it.togo.app.domain.model.RenameUserLevel3Result.Duplicate(duplicate.toDomain())
        }
        val updated = catalogDao.updateUserLevel3Name(id, trimmed)
        if (updated > 0) {
            it.togo.app.domain.model.RenameUserLevel3Result.Renamed(
                existing.copy(name = trimmed).toDomain()
            )
        } else {
            it.togo.app.domain.model.RenameUserLevel3Result.Invalid
        }
    }

    override suspend fun deleteUserLevel3(
        id: Long,
        deleteProducts: Boolean,
    ): it.togo.app.domain.model.DeleteUserLevel3Result = withContext(Dispatchers.IO) {
        catalogDao.deleteUserLevel3WithCleanup(id, deleteProducts)
    }

    /**
     * Tassonomia piatta con ogni livello ordinato alfabeticamente nel proprio gruppo.
     */
    override fun getTaxonomy(): Flow<List<TaxonomyLevel>> =
        combine(
            catalogDao.getLevel1(),
            catalogDao.getLevel2(),
            catalogDao.getLevel3()
        ) { level1s, level2s, level3s ->
            val result = mutableListOf<TaxonomyLevel>()
            level1s.map { it.toDomain() }
                .sortedWith(TaxonomyAlphabeticalOrder.comparator { it.name })
                .forEach { l1 ->
                    result.add(l1)
                    level2s.filter { it.level1Id == l1.id }
                        .map { it.toDomain() }
                        .sortedWith(TaxonomyAlphabeticalOrder.comparator { it.name })
                        .forEach { l2 ->
                            result.add(l2)
                            level3s.filter { it.level2Id == l2.id }
                                .map { it.toDomain() }
                                .sortedWith(TaxonomyAlphabeticalOrder.comparator { it.name })
                                .forEach { l3 -> result.add(l3) }
                        }
                    }
            result
        }
}
