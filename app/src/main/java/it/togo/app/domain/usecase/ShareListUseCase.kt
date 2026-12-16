package it.togo.app.domain.usecase

import it.togo.app.domain.action.buildSharedActionsText
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.catalog.TaxonomyAlphabeticalOrder
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.LearnedRulesRepository
import it.togo.app.domain.repository.ShoppingListRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class ShareListUseCase(
    private val shoppingListRepository: ShoppingListRepository,
    private val catalogRepository: CatalogRepository,
    private val learnedRulesRepository: LearnedRulesRepository? = null,
) {

    enum class Part {
        SHOPPING,
        ACTIONS,
    }

    suspend operator fun invoke(part: Part = Part.SHOPPING): android.content.Intent? = withContext(Dispatchers.IO) {
        if (part == Part.ACTIONS) {
            val actionsText = buildSharedActionsText(shoppingListRepository.getActions().first())
            if (actionsText.isBlank()) return@withContext null

            return@withContext android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, actionsText)
                .putExtra(android.content.Intent.EXTRA_SUBJECT, "Cose da fare TOGO")
        }

        val activeItems = shoppingListRepository.getActiveItems().first()
            .filter { !it.isChecked }

        if (activeItems.isEmpty()) return@withContext null

        val taxonomy = catalogRepository.getTaxonomy().first()
        val level1Map = taxonomy.filterIsInstance<TaxonomyLevel.Level1>().associateBy { it.id }
        val level2Map = taxonomy.filterIsInstance<TaxonomyLevel.Level2>().associateBy { it.id }
        val level3Map = taxonomy.filterIsInstance<TaxonomyLevel.Level3>().associateBy { it.id }
        val activeRulesByProductId = learnedRulesRepository?.getAll()?.first()
            ?.filter { it.isActive }
            ?.groupBy { it.productId }
            ?.mapValues { (_, rules) -> rules.maxByOrNull { it.lastAppliedAt } }
            .orEmpty()

        val displayNamesByItemId = mutableMapOf<String, String>()
        val effectiveL3ByItemId = mutableMapOf<String, Long>()
        val fallbackLevel3Id = level3Map.values
            .firstOrNull { it.name.equals("Alimentari da classificare", ignoreCase = true) }
            ?.id
        for (item in activeItems) {
            val product = catalogRepository.getById(item.productId)
            val displayName = product?.name ?: item.productName ?: continue
            val level3Id = item.level3Id?.takeIf { level3Map.containsKey(it) }
                ?: activeRulesByProductId[item.productId]?.level3Id?.takeIf { level3Map.containsKey(it) }
                ?: product?.level3Id?.takeIf { level3Map.containsKey(it) }
                ?: fallbackLevel3Id
                ?: continue
            displayNamesByItemId[item.id] = displayName
            effectiveL3ByItemId[item.id] = level3Id
        }

        val text = buildSharedText(activeItems, displayNamesByItemId, effectiveL3ByItemId, level1Map, level2Map, level3Map)

        android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, text)
            .putExtra(android.content.Intent.EXTRA_SUBJECT, "Lista spesa TOGO")
    }

    private fun buildSharedText(
        items: List<ShoppingItem>,
        displayNamesByItemId: Map<String, String>,
        effectiveL3ByItemId: Map<String, Long>,
        level1Map: Map<Long, TaxonomyLevel.Level1>,
        level2Map: Map<Long, TaxonomyLevel.Level2>,
        level3Map: Map<Long, TaxonomyLevel.Level3>
    ): String {
        val sb = StringBuilder()

        val itemsByL1 = items.groupBy { item ->
            val l3 = effectiveL3ByItemId[item.id]?.let { level3Map[it] }
            val l2 = l3?.let { level2Map[it.level2Id] }
            l2?.let { level1Map[it.level1Id] }
        }

        level1Map.values.sortedWith(TaxonomyAlphabeticalOrder.comparator { it.name }).forEach { l1 ->
            val l1Items = itemsByL1[l1] ?: return@forEach
            sb.appendLine("[${l1.name.uppercase()}]")

            val itemsByL2 = l1Items.groupBy { item ->
                val l3 = effectiveL3ByItemId[item.id]?.let { level3Map[it] }
                l3?.let { level2Map[it.level2Id] }
            }

            level2Map.values.filter { it.level1Id == l1.id }
                .sortedWith(TaxonomyAlphabeticalOrder.comparator { it.name }).forEach { l2 ->
                val l2Items = itemsByL2[l2] ?: return@forEach
                sb.appendLine("+ ${l2.name.uppercase()}")

                val itemsByL3 = l2Items.groupBy { item ->
                    effectiveL3ByItemId[item.id]?.let { level3Map[it] }
                }

                level3Map.values.filter { it.level2Id == l2.id }
                    .sortedWith(TaxonomyAlphabeticalOrder.comparator { it.name }).forEach { l3 ->
                    val l3Items = itemsByL3[l3] ?: return@forEach
                    sb.appendLine("- ${l3.name.uppercase()}")
                    l3Items.sortedWith(
                        TaxonomyAlphabeticalOrder.comparator { item ->
                            displayNamesByItemId[item.id].orEmpty()
                        },
                    ).forEach { item ->
                        val name = displayNamesByItemId[item.id] ?: return@forEach
                        sb.appendLine("  ${formatItem(item, name)}")
                    }
                }
            }
            sb.appendLine()
        }

        return sb.toString().trim()
    }

    /**
     * Riga voce: prodotto, marca e variante (quando presenti), quantità e unità.
     * Es. "Spaghetti Barilla integrale 2 pz".
     */
    private fun formatItem(
        item: ShoppingItem,
        productName: String,
    ): String {
        val parts = mutableListOf(productName)
        item.brand?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        item.variant?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        item.condition?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        if (item.hasQuantity) {
            parts.add(item.unit.format(item.quantity))
        }
        return parts.joinToString(" ")
    }
}
