package it.togo.app.domain.usecase

import it.togo.app.domain.catalog.ProductNameNormalizer
import it.togo.app.domain.category.AssignmentSource
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.UUID

/**
 * Payload strutturato di una voce pronta per il salvataggio o la risoluzione duplicato.
 */
data class VoiceItemDraft(
    val product: CanonicalProduct,
    val quantity: Double = 0.0,
    val unit: StandardUnit = StandardUnit.PIECE,
    val brand: String? = null,
    val variant: String? = null,
    val condition: String? = null,
    val spokenExpression: String? = null,
    val overrideLevel3Id: Long? = null,
)

/**
 * Azione effettivamente eseguita dal salvataggio/risoluzione duplicati.
 */
enum class DuplicateOutcomeAction {
    INSERTED,
    SUMMED,
    REPLACED,
    SEPARATED,
    INCOMPATIBLE_SUM,
    CANCELLED,
}

/**
 * Esito di [ResolveShoppingItemDuplicateUseCase].
 */
data class ResolveDuplicateResult(
    val action: DuplicateOutcomeAction,
    val savedItem: ShoppingItem? = null,
)

/**
 * Gestisce il salvataggio di una voce vocale in lista attiva e l'eventuale
 * risoluzione di un duplicato già attivo (`isChecked == false`) per lo stesso prodotto.
 */
class ResolveShoppingItemDuplicateUseCase(
    private val shoppingListRepository: ShoppingListRepository,
    private val userAttributeRepository: UserAttributeRepository? = null,
    private val assignCanonicalCategoryUseCase: AssignCanonicalCategoryUseCase? = null,
) {

    /**
     * Cerca una voce già presente in lista per [productId] (attiva o spuntata in "Presi").
     */
    suspend fun findActiveDuplicate(productId: Long): ShoppingItem? =
        shoppingListRepository.getAnyByProductId(productId)

    suspend fun findActiveDuplicate(
        product: CanonicalProduct,
        expression: String?,
        brand: String? = null,
        variant: String? = null,
        condition: String? = null,
    ): ShoppingItem? {
        val category = resolveLevel3Id(product, expression) ?: product.level3Id
        val matches = shoppingListRepository.getAllItems().first().filter {
            it.productId == product.id && (it.level3Id ?: product.level3Id) == category &&
                compatibleAttributes(it.brand, brand) &&
                compatibleAttributes(it.variant, variant) &&
                compatibleAttributes(it.condition, condition)
        }
        // Se più righe sono compatibili, non scegliere arbitrariamente quale modificare.
        return matches.singleOrNull()
    }

    /**
     * Verifica se la somma è matematicamente e semanticamente ammissibile:
     * entrambe le voci devono avere quantità > 0 e unità compatibili.
     */
    fun canSum(
        existing: ShoppingItem,
        newQuantity: Double,
        newUnit: StandardUnit,
        brand: String? = null,
        variant: String? = null,
        condition: String? = null,
    ): Boolean =
        !existing.isChecked &&
            existing.hasQuantity &&
            newQuantity.isFinite() &&
            newQuantity > 0.0 &&
            existing.unit.isCompatibleWith(newUnit) &&
            compatibleAttributes(existing.brand, brand) &&
            compatibleAttributes(existing.variant, variant) &&
            compatibleAttributes(existing.condition, condition)

    private fun compatibleAttributes(existing: String?, incoming: String?): Boolean =
        existing.isNullOrBlank() || incoming.isNullOrBlank() ||
            ProductNameNormalizer.normalize(existing) == ProductNameNormalizer.normalize(incoming)

    /**
     * Inserisce una nuova voce in lista (nessun duplicato o dopo conferma esplicita).
     */
    suspend fun saveNew(
        draft: VoiceItemDraft,
        nowMillis: Long = System.currentTimeMillis(),
    ): ResolveDuplicateResult {
        val item = buildNewShoppingItem(draft, nowMillis)
        shoppingListRepository.insert(item)
        rememberAttributesBestEffort(item.brand, item.variant)
        return ResolveDuplicateResult(
            action = DuplicateOutcomeAction.INSERTED,
            savedItem = item,
        )
    }

    /**
     * Applica la scelta [option] rispetto a [existing] già presente in lista.
     */
    suspend fun resolveDuplicate(
        existing: ShoppingItem,
        draft: VoiceItemDraft,
        option: ResolutionOption,
        nowMillis: Long = System.currentTimeMillis(),
    ): ResolveDuplicateResult {
        return when (option) {
            ResolutionOption.CANCEL -> {
                ResolveDuplicateResult(
                    action = DuplicateOutcomeAction.CANCELLED,
                    savedItem = null,
                )
            }

            ResolutionOption.SEPARATE -> {
                val item = buildNewShoppingItem(draft, nowMillis)
                shoppingListRepository.insert(item)
                rememberAttributesBestEffort(item.brand, item.variant)
                ResolveDuplicateResult(
                    action = DuplicateOutcomeAction.SEPARATED,
                    savedItem = item,
                )
            }

            ResolutionOption.REPLACE -> {
                val cleanQty = sanitizeQuantity(draft.quantity)
                val cleanBrand = normalizeOptionalAttr(draft.brand)
                val cleanVariant = normalizeVariant(draft.variant, draft.product.name)
                val cleanCondition = normalizeOptionalAttr(draft.condition)
                val resolvedLevel3Id = draft.overrideLevel3Id
                    ?: resolveLevel3Id(draft.product, draft.spokenExpression)
                val updated = existing.copy(
                    quantity = cleanQty,
                    unit = draft.unit,
                    brand = cleanBrand,
                    variant = cleanVariant,
                    condition = cleanCondition,
                    isChecked = false,
                    updatedAt = nowMillis,
                    productName = existing.productName ?: draft.product.name,
                    level3Id = resolvedLevel3Id ?: existing.level3Id,
                )
                shoppingListRepository.update(updated)
                rememberAttributesBestEffort(updated.brand, updated.variant)
                ResolveDuplicateResult(
                    action = DuplicateOutcomeAction.REPLACED,
                    savedItem = updated,
                )
            }

            ResolutionOption.SUM -> {
                val cleanQty = sanitizeQuantity(draft.quantity)
                if (!canSum(existing, cleanQty, draft.unit, draft.brand, draft.variant, draft.condition)) {
                    return ResolveDuplicateResult(
                        action = DuplicateOutcomeAction.INCOMPATIBLE_SUM,
                        savedItem = null,
                    )
                }
                val addedInExistingUnit = if (existing.unit == draft.unit) {
                    cleanQty
                } else {
                    draft.unit.convert(cleanQty, existing.unit) ?: cleanQty
                }
                val cleanBrand = normalizeOptionalAttr(draft.brand)
                val cleanVariant = normalizeVariant(draft.variant, draft.product.name)
                val cleanCondition = normalizeOptionalAttr(draft.condition)
                val resolvedLevel3Id = draft.overrideLevel3Id
                    ?: resolveLevel3Id(draft.product, draft.spokenExpression)

                val updated = existing.copy(
                    quantity = existing.quantity + addedInExistingUnit,
                    brand = cleanBrand ?: existing.brand,
                    variant = cleanVariant ?: existing.variant,
                    condition = cleanCondition ?: existing.condition,
                    isChecked = false,
                    updatedAt = nowMillis,
                    productName = existing.productName ?: draft.product.name,
                    level3Id = resolvedLevel3Id ?: existing.level3Id,
                )
                shoppingListRepository.update(updated)
                rememberAttributesBestEffort(cleanBrand, cleanVariant)
                ResolveDuplicateResult(
                    action = DuplicateOutcomeAction.SUMMED,
                    savedItem = updated,
                )
            }
        }
    }

    private suspend fun buildNewShoppingItem(
        draft: VoiceItemDraft,
        nowMillis: Long,
    ): ShoppingItem {
        val cleanQty = sanitizeQuantity(draft.quantity)
        val cleanBrand = normalizeOptionalAttr(draft.brand)
        val cleanVariant = normalizeVariant(draft.variant, draft.product.name)
        val cleanCondition = normalizeOptionalAttr(draft.condition)
        val resolvedLevel3Id = draft.overrideLevel3Id
            ?: resolveLevel3Id(draft.product, draft.spokenExpression)
            ?: draft.product.level3Id

        return ShoppingItem(
            id = UUID.randomUUID().toString(),
            productId = draft.product.id,
            quantity = cleanQty,
            unit = draft.unit,
            brand = cleanBrand,
            variant = cleanVariant,
            condition = cleanCondition,
            isChecked = false,
            createdAt = nowMillis,
            updatedAt = nowMillis,
            productName = draft.product.name,
            level3Id = resolvedLevel3Id,
        )
    }

    private suspend fun resolveLevel3Id(
        product: CanonicalProduct,
        spokenExpression: String?,
    ): Long? {
        val assign = assignCanonicalCategoryUseCase ?: return product.level3Id
        val query = spokenExpression?.trim()?.takeIf { it.isNotBlank() } ?: product.name
        var result = assign(product, query)
        if (result.source != AssignmentSource.LEARNED &&
            !query.equals(product.name, ignoreCase = true)
        ) {
            result = assign(product, product.name)
        }
        return result.suggestedLevel3Id
    }

    private fun sanitizeQuantity(quantity: Double): Double =
        if (quantity.isFinite() && quantity > 0.0) quantity else 0.0

    private fun normalizeOptionalAttr(value: String?): String? =
        value?.let { ProductNameNormalizer.capitalizeFirstWord(it) }?.ifBlank { null }

    private fun normalizeVariant(variant: String?, productName: String): String? {
        val cleaned = normalizeOptionalAttr(variant) ?: return null
        val normVariant = ProductNameNormalizer.normalize(cleaned)
        val normProduct = ProductNameNormalizer.normalize(productName)
        return if (normVariant == normProduct) null else cleaned
    }

    private suspend fun rememberAttributesBestEffort(brand: String?, variant: String?) {
        val repo = userAttributeRepository ?: return
        try {
            if (!brand.isNullOrBlank()) {
                repo.remember(UserAttributeType.BRAND, brand)
            }
            if (!variant.isNullOrBlank()) {
                repo.remember(UserAttributeType.VARIANT, variant)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Il salvataggio della voce resta prioritario rispetto al registro suggerimenti.
        }
    }
}
