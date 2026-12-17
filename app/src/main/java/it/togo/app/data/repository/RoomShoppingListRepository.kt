package it.togo.app.data.repository

import it.togo.app.data.database.dao.ActionItemDao
import it.togo.app.data.database.dao.ShoppingItemDao
import it.togo.app.data.database.dao.HistoryDao
import it.togo.app.data.database.TogoDatabase
import it.togo.app.data.database.entity.ActionItemEntity
import it.togo.app.data.database.entity.HistoricalItemEntity
import it.togo.app.data.database.entity.ShoppingItemEntity
import it.togo.app.domain.action.ActionTextNormalizer
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.ActionScope
import it.togo.app.domain.model.ActionUrgency
import it.togo.app.domain.model.AttributeSuggestions
import it.togo.app.domain.model.HistoricalItem
import it.togo.app.domain.model.ItemAttributes
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.repository.ShoppingListRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Locale
import androidx.room.withTransaction

class RoomShoppingListRepository(
    private val shoppingItemDao: ShoppingItemDao,
    private val historyDao: HistoryDao,
    private val actionItemDao: ActionItemDao,
    private val database: TogoDatabase,
) : ShoppingListRepository {

    override fun getAllItems(): Flow<List<ShoppingItem>> =
        shoppingItemDao.getAll().map { entities ->
            entities.map { it.toDomain() }
        }

    override fun getActiveItems(): Flow<List<ShoppingItem>> =
        getAllItems().map { items -> items.filter { !it.isChecked } }

    override fun getCheckedItems(): Flow<List<ShoppingItem>> =
        getAllItems().map { items -> items.filter { it.isChecked } }

    override suspend fun insert(item: ShoppingItem) {
        withContext(Dispatchers.IO) {
            shoppingItemDao.insert(item.toEntity())
        }
    }

    override suspend fun update(item: ShoppingItem) {
        withContext(Dispatchers.IO) {
            shoppingItemDao.update(item.toEntity())
        }
    }

    override suspend fun delete(itemId: String) {
        withContext(Dispatchers.IO) {
            shoppingItemDao.deleteById(itemId)
        }
    }

    override suspend fun getByProductId(productId: Long): ShoppingItem? =
        withContext(Dispatchers.IO) {
            shoppingItemDao.getActiveByProductId(productId)?.toDomain()
        }

    override suspend fun getAnyByProductId(productId: Long): ShoppingItem? =
        withContext(Dispatchers.IO) {
            shoppingItemDao.getAnyByProductId(productId)?.toDomain()
        }

    override suspend fun <T> withImportTransaction(block: suspend () -> T): T =
        database.withTransaction { block() }

    override fun getAttributeSuggestions(): Flow<AttributeSuggestions> =
        combine(
            shoppingItemDao.getBrands(),
            shoppingItemDao.getVariants(),
            historyDao.getBrands(),
            historyDao.getVariants(),
        ) { shoppingBrands, shoppingVariants, historyBrands, historyVariants ->
            AttributeSuggestions(
                brands = mergeValues(shoppingBrands, historyBrands),
                variants = mergeValues(shoppingVariants, historyVariants),
            )
        }

    override suspend fun getLastAttributes(productId: Long): ItemAttributes? =
        withContext(Dispatchers.IO) {
            // La lista attiva riflette l'ultima intenzione dell'utente: se la
            // voce è ancora lì, i suoi attributi sono i più recenti. Solo in
            // mancanza si guarda l'acquisto più recente nello storico.
            val attributes = shoppingItemDao.getActiveByProductId(productId)?.let {
                ItemAttributes(it.brand, it.variant, it.condition)
            } ?: historyDao.getByProductIds(listOf(productId))
                .maxByOrNull { it.purchasedAt }
                ?.let { ItemAttributes(it.brand, it.variant, it.condition) }
            attributes?.takeUnless { it.isEmpty }
        }

    // --- Azioni "Cose da fare" (Epic 8) ---

    override fun getActions(): Flow<List<ActionItem>> =
        actionItemDao.getAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun addAction(action: ActionItem) {
        withContext(Dispatchers.IO) {
            actionItemDao.insert(action.toEntity())
        }
    }

    override suspend fun updateAction(action: ActionItem) {
        withContext(Dispatchers.IO) {
            actionItemDao.update(action.toEntity())
        }
    }

    override suspend fun deleteAction(actionId: String) {
        withContext(Dispatchers.IO) {
            actionItemDao.deleteById(actionId)
        }
    }

    override suspend fun checkOffAction(actionId: String, checked: Boolean) {
        withContext(Dispatchers.IO) {
            actionItemDao.setChecked(
                id = actionId,
                checked = checked,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    override suspend fun deleteCheckedActions(): Int = withContext(Dispatchers.IO) {
        actionItemDao.deleteChecked()
    }

    override suspend fun checkDuplicateAction(
        normalizedText: String,
        scope: ActionScope,
        urgency: ActionUrgency,
        excludeActionId: String?,
    ): Boolean = withContext(Dispatchers.IO) {
        if (excludeActionId == null) {
            actionItemDao.checkDuplicate(
                testoNormalizzato = normalizedText,
                ambito = scope.label,
                urgenza = urgency.label,
            )
        } else {
            actionItemDao.checkDuplicateExcluding(
                testoNormalizzato = normalizedText,
                ambito = scope.label,
                urgenza = urgency.label,
                excludeId = excludeActionId,
            )
        }
    }

    /**
     * Deduplica case-insensitive ("Coop" e "coop" sono la stessa marca) e
     * ordina alfabeticamente i valori ricordati.
     */
    private fun mergeValues(vararg lists: List<String>): List<String> =
        lists.asSequence()
            .flatten()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .sortedBy { it.lowercase(Locale.ROOT) }
            .toList()

    override suspend fun checkout(checkedItemIds: List<String>): Boolean =
        withContext(Dispatchers.IO) {
            if (checkedItemIds.isEmpty()) return@withContext true

            database.withTransaction {
                // Batch read all checked items in one query
                val checkedItems = shoppingItemDao.getByIds(checkedItemIds)
                    .map { it.toDomain() }

                if (checkedItems.isEmpty()) return@withTransaction true

                val defaultCategories = checkedItems.map { it.productId }.distinct().associateWith {
                    database.catalogDao().getById(it)?.level3Id
                }

                // Lo storico distingue le varianti e separa unità fisicamente
                // incompatibili quando coesistono nello stesso checkout.
                val checkedGroups = checkedItems.groupBy {
                    HistoryGroupKey.of(
                        productId = it.productId,
                        brand = it.brand,
                        variant = it.variant,
                        condition = it.condition,
                        level3Id = it.level3Id ?: defaultCategories[it.productId],
                        unitFamily = it.unit.baseUnit,
                    )
                }
                val productIds = checkedGroups.keys.map { it.variantKey.productId }.distinct()
                val existingRows = historyDao.getByProductIds(productIds)

                val availableExistingIds = existingRows.map { it.id }.toMutableSet()
                val existingByExactUnit = existingRows.groupBy {
                    HistoryGroupKey.of(
                        productId = it.productId,
                        brand = it.brand,
                        variant = it.variant,
                        condition = it.condition,
                        level3Id = it.level3Id,
                        unitFamily = it.lastUnit.baseUnit,
                    )
                }
                val existingByVariant = existingRows.groupBy {
                    HistoryKey.of(it.productId, it.brand, it.variant, it.condition, it.level3Id)
                }
                val legacyByProduct = existingRows
                    .filter { it.brand == null && it.variant == null && it.condition == null }
                    .groupBy { it.productId }

                // Pass 1: abbina prima le righe con stessa variante e stessa dimensione unità.
                val matchedExisting = mutableMapOf<HistoryGroupKey, HistoricalItemEntity?>()
                for (groupKey in checkedGroups.keys) {
                    val match = existingByExactUnit[groupKey]
                        ?.firstOrNull { it.id in availableExistingIds }
                    if (match != null) {
                        availableExistingIds.remove(match.id)
                        matchedExisting[groupKey] = match
                    }
                }
                // Pass 2: per le restanti, usa la stessa variante (cambio unità nel tempo) o legacy.
                for (groupKey in checkedGroups.keys) {
                    if (groupKey in matchedExisting) continue
                    val match = existingByVariant[groupKey.variantKey]
                        ?.firstOrNull { it.id in availableExistingIds }
                        ?: legacyByProduct[groupKey.variantKey.productId]
                            ?.firstOrNull { it.id in availableExistingIds && it.level3Id == groupKey.variantKey.level3Id }
                    if (match != null) {
                        availableExistingIds.remove(match.id)
                    }
                    matchedExisting[groupKey] = match
                }

                val now = System.currentTimeMillis()
                val historicalItems = checkedGroups.map { (groupKey, items) ->
                    val existing = matchedExisting[groupKey]
                    val (totalQuantity, targetUnit) = aggregateCheckedGroup(items)
                    val firstItem = items.first()
                    if (existing != null) {
                        existing.toDomain().increment(
                            quantity = totalQuantity,
                            unit = targetUnit,
                            // Conserva la forma scritta dall'utente (capitalized), non
                            // quella normalizzata usata solo per il confronto.
                            brand = firstItem.brand,
                            variant = firstItem.variant,
                            condition = firstItem.condition,
                            productName = existing.productName ?: firstItem.productName,
                            level3Id = groupKey.variantKey.level3Id,
                        ).toEntity()
                    } else {
                        HistoricalItem(
                            id = firstItem.id,
                            productId = groupKey.variantKey.productId,
                            lastQuantity = totalQuantity,
                            lastUnit = targetUnit,
                            brand = firstItem.brand,
                            variant = firstItem.variant,
                            condition = firstItem.condition,
                            purchasedAt = now,
                            purchaseCount = 1,
                            productName = firstItem.productName,
                            level3Id = groupKey.variantKey.level3Id,
                        ).toEntity()
                    }
                }

                // Upsert to history
                historicalItems.forEach { historyDao.upsertHistorical(it) }

                // Delete from shopping list - verify all items deleted
                val deletedCount = shoppingItemDao.deleteByIds(checkedItemIds)
                if (deletedCount != checkedItemIds.size) {
                    throw IllegalStateException("Expected to delete ${checkedItemIds.size} items but deleted $deletedCount")
                }

                true
            }
        }

    private fun aggregateCheckedGroup(
        items: List<ShoppingItem>,
    ): Pair<Double, StandardUnit> {
        val first = items.first()
        if (items.size == 1) return first.quantity to first.unit

        val targetUnit = when {
            items.any { it.unit == StandardUnit.KILOGRAM } -> StandardUnit.KILOGRAM
            items.any { it.unit == StandardUnit.LITER } -> StandardUnit.LITER
            else -> first.unit
        }
        val totalQuantity = items.sumOf { item ->
            when {
                !targetUnit.isValidQuantity(item.quantity) -> 0.0
                item.unit == targetUnit -> item.quantity
                else -> item.unit.convert(item.quantity, targetUnit) ?: 0.0
            }
        }
        return totalQuantity to targetUnit
    }
}

private data class HistoryGroupKey(
    val variantKey: HistoryKey,
    val unitFamily: StandardUnit,
) {
    companion object {
        fun of(
            productId: Long,
            brand: String?,
            variant: String?,
            condition: String?,
            level3Id: Long?,
            unitFamily: StandardUnit,
        ): HistoryGroupKey = HistoryGroupKey(
            variantKey = HistoryKey.of(productId, brand, variant, condition, level3Id),
            unitFamily = unitFamily,
        )
    }
}

private data class HistoryKey(
    val productId: Long,
    val brand: String?,
    val variant: String?,
    val condition: String?,
    val level3Id: Long?,
) {
    companion object {
        /** Chiave case-insensitive su marca, variante e conservazione. */
        fun of(
            productId: Long,
            brand: String?,
            variant: String?,
            condition: String?,
            level3Id: Long?,
        ): HistoryKey = HistoryKey(
            productId = productId,
            brand = normalize(brand),
            variant = normalize(variant),
            condition = normalize(condition),
            level3Id = level3Id,
        )

        private fun normalize(value: String?): String? =
            value?.trim()?.lowercase(Locale.ROOT)?.ifEmpty { null }
    }
}

private fun ActionItemEntity.toDomain(): ActionItem = ActionItem(
    id = id,
    text = testo,
    scope = ActionScope.fromLabel(ambito),
    urgency = ActionUrgency.fromLabel(urgenza),
    isChecked = statoSpunta,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun ActionItem.toEntity(): ActionItemEntity = ActionItemEntity(
    id = id,
    testo = text,
    ambito = scope.label,
    urgenza = urgency.label,
    statoSpunta = isChecked,
    createdAt = createdAt,
    updatedAt = updatedAt,
    // La chiave di deduplica è calcolata nel domain e salvata esplicitamente:
    // un copy() dell'entità non ricalcolerebbe il default.
    testoNormalizzato = ActionTextNormalizer.normalize(text),
)
