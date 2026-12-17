package it.togo.app.domain.voice

import it.togo.app.domain.catalog.ProductNameNormalizer
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ProductAttribute
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.parser.VoiceCommandParser
import it.togo.app.domain.product.ProductUnitResolver
import it.togo.app.domain.usecase.DuplicateOutcomeAction
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import it.togo.app.domain.usecase.VoiceItemDraft
import it.togo.app.domain.usecase.VoiceProductResolution

/**
 * Macchina a stati conversazionale pura (JVM) per l'assistente vocale Togo.
 *
 * Gestisce un singolo prodotto per sessione, interamente offline:
 * - ascolto iniziale -> lookup catalogo -> handoff manuale se 0 match;
 * - disambiguazione (fino a 5 mostrati, 3 pronunciati) se >1 match;
 * - raccolta guidata dei soli campi opzionali pertinenti all'L3 non ancora valorizzati;
 * - opzione A su duplicato attivo (`ResolvingDuplicate`) o conferma esplicita (`ConfirmingSummary`);
 * - resilienza errori con massimo [VoiceDialogSnapshot.DEFAULT_MAX_RETRIES_PER_STEP] retry per step
 *   prima di fermarsi sui controlli manuali touch senza auto-salvataggi.
 */
class VoiceDialogEngine(
    private val commandParser: VoiceCommandParser,
    private val resolveVoiceProductUseCase: ResolveVoiceProductUseCase,
    private val resolveDuplicateUseCase: ResolveShoppingItemDuplicateUseCase,
    private val turnParser: VoiceTurnParser = VoiceTurnParser(commandParser),
    private val promptBuilder: VoicePromptBuilder = VoicePromptBuilder(),
) {

    fun startSession(): VoiceDialogSnapshot = VoiceDialogSnapshot(
        step = VoiceDialogStep.ListeningInitial,
        promptToSpeak = null,
        shouldListenNext = true,
    )

    suspend fun onUtterance(
        snapshot: VoiceDialogSnapshot,
        rawText: String,
        knownBrands: Collection<String> = emptyList(),
    ): VoiceDialogSnapshot {
        if (snapshot.isTerminal) return snapshot

        val trimmed = rawText.trim()
        val updatedSnapshot = snapshot.copy(lastHeardText = trimmed)
        val activeStep = unwrapStep(snapshot.step)

        return when (activeStep) {
            VoiceDialogStep.Idle,
            VoiceDialogStep.ListeningInitial,
            -> handleInitialUtterance(updatedSnapshot, trimmed, knownBrands)

            is VoiceDialogStep.Disambiguating ->
                handleDisambiguationUtterance(updatedSnapshot, activeStep, trimmed, knownBrands)

            is VoiceDialogStep.AskingQuantity ->
                handleQuantityUtterance(updatedSnapshot, activeStep, trimmed, knownBrands)

            VoiceDialogStep.AskingBrand ->
                handleAttributeUtterance(updatedSnapshot, AttributeFieldKind.BRAND, emptyList(), trimmed, knownBrands)

            VoiceDialogStep.AskingVariant ->
                handleAttributeUtterance(updatedSnapshot, AttributeFieldKind.VARIANT, emptyList(), trimmed, knownBrands)

            is VoiceDialogStep.AskingCondition ->
                handleAttributeUtterance(updatedSnapshot, AttributeFieldKind.CONDITION, activeStep.options, trimmed, knownBrands)

            is VoiceDialogStep.ResolvingDuplicate ->
                handleDuplicateUtterance(updatedSnapshot, activeStep, trimmed)

            VoiceDialogStep.ConfirmingSummary ->
                handleConfirmationUtterance(updatedSnapshot, trimmed)

            is VoiceDialogStep.RetryPaused,
            is VoiceDialogStep.HandoffManualNewProduct,
            is VoiceDialogStep.CompletedSaved,
            VoiceDialogStep.Cancelled,
            -> snapshot
        }
    }

    fun onRecognitionFailure(
        snapshot: VoiceDialogSnapshot,
        result: VoiceRecognitionResult,
    ): VoiceDialogSnapshot {
        if (snapshot.isTerminal) return snapshot
        val activeStep = unwrapStep(snapshot.step)
        if (activeStep == VoiceDialogStep.Idle) return snapshot

        if (result is VoiceRecognitionResult.Error && !VoiceErrorRecovery.canRetry(result.code)) {
            return snapshot.copy(
                step = VoiceDialogStep.RetryPaused(
                    pausedStep = activeStep,
                    reason = VoiceErrorRecovery.getUserMessage(result.code),
                    isPermissionError = result.code == ErrorCode.MISSING_PERMISSION,
                ),
                promptToSpeak = null,
                shouldListenNext = false,
            )
        }

        if (result is VoiceRecognitionResult.Cancelled) {
            return snapshot.copy(
                step = VoiceDialogStep.RetryPaused(
                    pausedStep = activeStep,
                    reason = "Ascolto interrotto. Tocca Riprova o usa i controlli.",
                ),
                promptToSpeak = null,
                shouldListenNext = false,
            )
        }

        return handleStepFailure(snapshot, retryPromptForStep(snapshot, activeStep))
    }

    suspend fun selectCandidate(
        snapshot: VoiceDialogSnapshot,
        product: CanonicalProduct,
    ): VoiceDialogSnapshot {
        if (snapshot.isTerminal) return snapshot
        return initializeProductDraft(
            snapshot = snapshot.copy(retryCountInCurrentStep = 0),
            product = product,
            initialCommand = snapshot.initialCommand,
            trailingCommand = null,
        )
    }

    suspend fun skipCurrentStep(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot {
        if (snapshot.isTerminal) return snapshot
        val activeStep = unwrapStep(snapshot.step)
        val skipped = when (activeStep) {
            is VoiceDialogStep.AskingQuantity -> snapshot.copy(
                quantity = 0.0,
                hasQuantityBeenAddressed = true,
                retryCountInCurrentStep = 0,
            )

            VoiceDialogStep.AskingBrand -> snapshot.copy(
                brand = null,
                hasBrandBeenAddressed = true,
                retryCountInCurrentStep = 0,
            )

            VoiceDialogStep.AskingVariant -> snapshot.copy(
                variant = null,
                hasVariantBeenAddressed = true,
                retryCountInCurrentStep = 0,
            )

            is VoiceDialogStep.AskingCondition -> snapshot.copy(
                condition = null,
                hasConditionBeenAddressed = true,
                retryCountInCurrentStep = 0,
            )

            else -> return snapshot
        }
        return advanceToNextStep(skipped)
    }

    suspend fun finishEarlyOrConfirm(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot {
        if (snapshot.isTerminal) return snapshot
        val activeStep = unwrapStep(snapshot.step)
        if (activeStep == VoiceDialogStep.ConfirmingSummary) {
            return saveNewConfirmed(snapshot)
        }
        if (snapshot.selectedProduct == null) return snapshot

        return advanceToNextStep(
            snapshot.copy(
                hasQuantityBeenAddressed = true,
                hasBrandBeenAddressed = true,
                hasVariantBeenAddressed = true,
                hasConditionBeenAddressed = true,
                retryCountInCurrentStep = 0,
            ),
        )
    }

    suspend fun selectDuplicateOption(
        snapshot: VoiceDialogSnapshot,
        option: ResolutionOption,
    ): VoiceDialogSnapshot {
        if (snapshot.isTerminal) return snapshot
        val activeStep = unwrapStep(snapshot.step) as? VoiceDialogStep.ResolvingDuplicate
            ?: return snapshot

        if (option == ResolutionOption.SUM && !activeStep.canSum) {
            return handleStepFailure(
                snapshot,
                promptBuilder.incompatibleDuplicateSumPrompt(activeStep.existingItem, snapshot.unit),
            )
        }

        return saveDuplicateResolution(snapshot, activeStep.existingItem, option)
    }

    fun retryPausedStep(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot {
        val paused = snapshot.step as? VoiceDialogStep.RetryPaused ?: return snapshot
        val restored = snapshot.copy(
            step = paused.pausedStep,
            retryCountInCurrentStep = 0,
            shouldListenNext = true,
        )
        return restored.copy(
            promptToSpeak = if (paused.pausedStep == VoiceDialogStep.ListeningInitial) {
                "Dimmi cosa vuoi aggiungere."
            } else {
                retryPromptForStep(restored, paused.pausedStep)
            },
        )
    }

    fun requestManualInput(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot {
        if (snapshot.isTerminal) return snapshot
        return handoffFromCurrent(snapshot)
    }

    fun cancel(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot =
        cancelledSnapshot(snapshot)

    private suspend fun handleInitialUtterance(
        snapshot: VoiceDialogSnapshot,
        rawText: String,
        knownBrands: Collection<String>,
    ): VoiceDialogSnapshot {
        val control = turnParser.detectGlobalControl(ProductNameNormalizer.normalize(rawText))
        when (control) {
            VoiceGlobalControl.CANCEL_SESSION -> return cancelledSnapshot(snapshot)
            VoiceGlobalControl.OPEN_MANUAL -> return snapshot.copy(
                step = VoiceDialogStep.HandoffManualNewProduct(
                    prefillName = "",
                    prefillCommand = ParsedCommand(""),
                ),
                promptToSpeak = promptBuilder.notFoundManualHandoffPrompt(""),
                shouldListenNext = false,
            )

            VoiceGlobalControl.REPEAT_PROMPT -> return repeatCurrentStepPrompt(snapshot)
            VoiceGlobalControl.FINISH_EARLY,
            VoiceGlobalControl.SKIP_FIELD,
            null,
            -> Unit
        }

        val parsedCommand = commandParser.parse(rawText, knownBrands)
        val exactProduct = resolveVoiceProductUseCase.findExactSpokenProduct(rawText)
        val command = if (exactProduct != null) parsedCommand.copy(productName = exactProduct.name, variant = null) else parsedCommand
        if (command.productName.isBlank()) {
            return handleStepFailure(
                snapshot,
                "Non ho capito il prodotto. Dimmi cosa vuoi aggiungere.",
            )
        }

        val resolution = exactProduct?.let { VoiceProductResolution(it.name, listOf(it)) }
            ?: resolveVoiceProductUseCase(command)
        val withQuery = snapshot.copy(
            spokenQuery = resolution.query,
            initialCommand = command,
        )

        return when {
            resolution.products.isEmpty() -> {
                val prefillName = ProductNameNormalizer.capitalizeFirstWord(
                    resolution.query.ifBlank { command.productName },
                )
                withQuery.copy(
                    step = VoiceDialogStep.HandoffManualNewProduct(
                        prefillName = prefillName,
                        prefillCommand = command,
                    ),
                    retryCountInCurrentStep = 0,
                    promptToSpeak = promptBuilder.notFoundManualHandoffPrompt(prefillName),
                    shouldListenNext = false,
                )
            }

            resolution.products.size > 1 -> {
                val visible = resolution.products.take(VoiceTurnParser.MAX_VISIBLE_DISAMBIGUATION_CANDIDATES)
                withQuery.copy(
                    step = VoiceDialogStep.Disambiguating(
                        query = resolution.query,
                        candidates = visible,
                    ),
                    retryCountInCurrentStep = 0,
                    promptToSpeak = promptBuilder.disambiguationPrompt(resolution.query, visible),
                    shouldListenNext = true,
                )
            }

            else -> {
                initializeProductDraft(
                    snapshot = withQuery.copy(retryCountInCurrentStep = 0),
                    product = resolution.products.single(),
                    initialCommand = command,
                    trailingCommand = null,
                )
            }
        }
    }

    private suspend fun handleDisambiguationUtterance(
        snapshot: VoiceDialogSnapshot,
        step: VoiceDialogStep.Disambiguating,
        rawText: String,
        knownBrands: Collection<String>,
    ): VoiceDialogSnapshot {
        return when (val choice = turnParser.parseDisambiguationChoice(rawText, step.candidates, knownBrands)) {
            is DisambiguationTurnResult.Selected -> initializeProductDraft(
                snapshot = snapshot.copy(retryCountInCurrentStep = 0),
                product = choice.product,
                initialCommand = snapshot.initialCommand,
                trailingCommand = choice.trailingCommand,
            )

            DisambiguationTurnResult.NewProduct -> handoffFromCurrent(
                snapshot = snapshot,
                spokenPrompt = promptBuilder.manualHandoffFromSelectionPrompt(step.query),
            )

            DisambiguationTurnResult.RepeatPrompt -> repeatCurrentStepPrompt(snapshot)
            DisambiguationTurnResult.Cancel -> cancelledSnapshot(snapshot)
            DisambiguationTurnResult.Unrecognized -> handleStepFailure(
                snapshot,
                promptBuilder.disambiguationPrompt(step.query, step.candidates, isRetry = true),
            )
        }
    }

    private suspend fun handleQuantityUtterance(
        snapshot: VoiceDialogSnapshot,
        step: VoiceDialogStep.AskingQuantity,
        rawText: String,
        knownBrands: Collection<String>,
    ): VoiceDialogSnapshot {
        return when (val result = turnParser.parseQuantityTurn(rawText, step.compatibleUnits, knownBrands)) {
            is QuantityTurnResult.Control -> when (result.action) {
                VoiceGlobalControl.CANCEL_SESSION -> cancelledSnapshot(snapshot)
                VoiceGlobalControl.OPEN_MANUAL -> handoffFromCurrent(snapshot)
                VoiceGlobalControl.REPEAT_PROMPT -> repeatCurrentStepPrompt(snapshot)
                VoiceGlobalControl.SKIP_FIELD -> advanceToNextStep(
                    snapshot.copy(
                        quantity = 0.0,
                        hasQuantityBeenAddressed = true,
                        retryCountInCurrentStep = 0,
                    ),
                )

                VoiceGlobalControl.FINISH_EARLY -> advanceToNextStep(
                    snapshot.copy(
                        quantity = 0.0,
                        hasQuantityBeenAddressed = true,
                        hasBrandBeenAddressed = true,
                        hasVariantBeenAddressed = true,
                        hasConditionBeenAddressed = true,
                        retryCountInCurrentStep = 0,
                    ),
                )
            }

            is QuantityTurnResult.Parsed -> {
                val brand = result.bonusBrand
                    ?.let { ProductNameNormalizer.capitalizeFirstWord(it) }
                    ?.ifBlank { null }
                    ?: snapshot.brand
                val hasBrand = snapshot.hasBrandBeenAddressed || !brand.isNullOrBlank()
                val matchedCondition = result.bonusCondition?.let { cond ->
                    matchConditionFromProduct(cond, snapshot.productAttributes?.conditionOptions.orEmpty())
                }
                val condition = matchedCondition ?: snapshot.condition
                val hasCondition = snapshot.hasConditionBeenAddressed || !condition.isNullOrBlank()

                advanceToNextStep(
                    snapshot.copy(
                        quantity = result.quantity,
                        unit = result.unit,
                        hasQuantityBeenAddressed = true,
                        brand = brand,
                        hasBrandBeenAddressed = hasBrand,
                        condition = condition,
                        hasConditionBeenAddressed = hasCondition,
                        retryCountInCurrentStep = 0,
                    ),
                )
            }

            is QuantityTurnResult.IncompatibleUnit -> handleStepFailure(
                snapshot,
                promptBuilder.incompatibleUnitPrompt(result.spokenUnit, result.compatibleUnits),
            )

            QuantityTurnResult.Unrecognized -> handleStepFailure(
                snapshot,
                promptBuilder.askQuantityPrompt(snapshot.selectedProduct?.name.orEmpty(), isRetry = true),
            )
        }
    }

    private suspend fun handleAttributeUtterance(
        snapshot: VoiceDialogSnapshot,
        kind: AttributeFieldKind,
        options: List<String>,
        rawText: String,
        knownBrands: Collection<String>,
    ): VoiceDialogSnapshot {
        return when (val result = turnParser.parseAttributeTurn(rawText, kind, knownBrands, options)) {
            is AttributeTurnResult.Control -> when (result.action) {
                VoiceGlobalControl.CANCEL_SESSION -> cancelledSnapshot(snapshot)
                VoiceGlobalControl.OPEN_MANUAL -> handoffFromCurrent(snapshot)
                VoiceGlobalControl.REPEAT_PROMPT -> repeatCurrentStepPrompt(snapshot)
                VoiceGlobalControl.SKIP_FIELD -> {
                    val next = when (kind) {
                        AttributeFieldKind.BRAND -> snapshot.copy(brand = null, hasBrandBeenAddressed = true)
                        AttributeFieldKind.VARIANT -> snapshot.copy(variant = null, hasVariantBeenAddressed = true)
                        AttributeFieldKind.CONDITION -> snapshot.copy(condition = null, hasConditionBeenAddressed = true)
                    }
                    advanceToNextStep(next.copy(retryCountInCurrentStep = 0))
                }

                VoiceGlobalControl.FINISH_EARLY -> advanceToNextStep(
                    snapshot.copy(
                        hasBrandBeenAddressed = true,
                        hasVariantBeenAddressed = true,
                        hasConditionBeenAddressed = true,
                        retryCountInCurrentStep = 0,
                    ),
                )
            }

            is AttributeTurnResult.Value -> {
                val next = when (kind) {
                    AttributeFieldKind.BRAND -> snapshot.copy(
                        brand = result.cleanedValue,
                        hasBrandBeenAddressed = true,
                    )

                    AttributeFieldKind.VARIANT -> snapshot.copy(
                        variant = result.cleanedValue,
                        hasVariantBeenAddressed = true,
                    )

                    AttributeFieldKind.CONDITION -> snapshot.copy(
                        condition = result.cleanedValue,
                        hasConditionBeenAddressed = true,
                    )
                }
                advanceToNextStep(next.copy(retryCountInCurrentStep = 0))
            }

            AttributeTurnResult.Unrecognized -> {
                val retryPrompt = when (kind) {
                    AttributeFieldKind.BRAND -> promptBuilder.askBrandPrompt(
                        snapshot.selectedProduct?.name.orEmpty(),
                        isRetry = true,
                    )

                    AttributeFieldKind.VARIANT -> promptBuilder.askVariantPrompt(isRetry = true)
                    AttributeFieldKind.CONDITION -> promptBuilder.askConditionPrompt(options, isRetry = true)
                }
                handleStepFailure(snapshot, retryPrompt)
            }
        }
    }

    private suspend fun handleDuplicateUtterance(
        snapshot: VoiceDialogSnapshot,
        step: VoiceDialogStep.ResolvingDuplicate,
        rawText: String,
    ): VoiceDialogSnapshot {
        return when (val choice = turnParser.parseDuplicateChoice(rawText)) {
            DuplicateTurnResult.RepeatPrompt -> repeatCurrentStepPrompt(snapshot)

            is DuplicateTurnResult.Chosen -> {
                if (choice.option == ResolutionOption.SUM && !step.canSum) {
                    handleStepFailure(
                        snapshot,
                        promptBuilder.incompatibleDuplicateSumPrompt(step.existingItem, snapshot.unit),
                    )
                } else {
                    saveDuplicateResolution(snapshot, step.existingItem, choice.option)
                }
            }

            DuplicateTurnResult.Unrecognized -> handleStepFailure(
                snapshot,
                promptBuilder.resolveDuplicatePrompt(
                    productName = snapshot.selectedProduct?.name.orEmpty(),
                    existingItem = step.existingItem,
                    draftQuantity = snapshot.quantity,
                    draftUnit = snapshot.unit,
                    canSum = step.canSum,
                    isRetry = true,
                ),
            )
        }
    }

    private suspend fun handleConfirmationUtterance(
        snapshot: VoiceDialogSnapshot,
        rawText: String,
    ): VoiceDialogSnapshot {
        return when (turnParser.parseConfirmationChoice(rawText)) {
            ConfirmationTurnResult.Confirmed -> saveNewConfirmed(snapshot)
            ConfirmationTurnResult.Declined -> cancelledSnapshot(snapshot)
            ConfirmationTurnResult.OpenManual -> handoffFromCurrent(snapshot)
            ConfirmationTurnResult.RepeatPrompt -> repeatCurrentStepPrompt(snapshot)
            ConfirmationTurnResult.Unrecognized -> {
                val product = snapshot.selectedProduct ?: return cancelledSnapshot(snapshot)
                handleStepFailure(
                    snapshot,
                    promptBuilder.confirmSummaryPrompt(
                        product = product,
                        quantity = snapshot.quantity,
                        unit = snapshot.unit,
                        brand = snapshot.brand,
                        variant = snapshot.variant,
                        condition = snapshot.condition,
                        isRetry = true,
                    ),
                )
            }
        }
    }

    private fun repeatCurrentStepPrompt(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot {
        val activeStep = unwrapStep(snapshot.step)
        val product = snapshot.selectedProduct
        val prompt = when (activeStep) {
            VoiceDialogStep.Idle,
            VoiceDialogStep.ListeningInitial,
            -> "Dimmi pure cosa vuoi aggiungere."

            is VoiceDialogStep.Disambiguating ->
                promptBuilder.disambiguationPrompt(activeStep.query, activeStep.candidates, isRetry = false)

            is VoiceDialogStep.AskingQuantity ->
                promptBuilder.askQuantityPrompt(product?.name.orEmpty(), isRetry = false)

            VoiceDialogStep.AskingBrand ->
                promptBuilder.askBrandPrompt(product?.name.orEmpty(), isRetry = false)

            VoiceDialogStep.AskingVariant ->
                promptBuilder.askVariantPrompt(isRetry = false)

            is VoiceDialogStep.AskingCondition ->
                promptBuilder.askConditionPrompt(activeStep.options, isRetry = false)

            is VoiceDialogStep.ResolvingDuplicate ->
                promptBuilder.resolveDuplicatePrompt(
                    productName = product?.name.orEmpty(),
                    existingItem = activeStep.existingItem,
                    draftQuantity = snapshot.quantity,
                    draftUnit = snapshot.unit,
                    canSum = activeStep.canSum,
                    isRetry = false,
                )

            VoiceDialogStep.ConfirmingSummary ->
                if (product != null) {
                    promptBuilder.confirmSummaryPrompt(
                        product = product,
                        quantity = snapshot.quantity,
                        unit = snapshot.unit,
                        brand = snapshot.brand,
                        variant = snapshot.variant,
                        condition = snapshot.condition,
                        isRetry = false,
                    )
                } else {
                    "Confermi di aggiungere questo prodotto?"
                }

            is VoiceDialogStep.RetryPaused,
            is VoiceDialogStep.HandoffManualNewProduct,
            is VoiceDialogStep.CompletedSaved,
            VoiceDialogStep.Cancelled,
            -> snapshot.promptToSpeak.orEmpty()
        }
        return snapshot.copy(
            step = activeStep,
            promptToSpeak = prompt,
            shouldListenNext = true,
        )
    }

    private suspend fun initializeProductDraft(
        snapshot: VoiceDialogSnapshot,
        product: CanonicalProduct,
        initialCommand: ParsedCommand?,
        trailingCommand: ParsedCommand?,
    ): VoiceDialogSnapshot {
        val compatibleUnits = ProductUnitResolver.forProduct(product)
        val rawAttrs = ProductAttribute.forLevel3(product.level3Id, product.level3Name.orEmpty())
        val effectiveAttrs = rawAttrs.copy(
            hasBrand = rawAttrs.hasBrand && product.showBrand,
            hasVariant = rawAttrs.hasVariant && product.showVariant,
            hasCondition = rawAttrs.hasCondition && product.showCondition,
        )

        val defaultUnit = if (StandardUnit.PIECE in compatibleUnits) {
            StandardUnit.PIECE
        } else {
            compatibleUnits.firstOrNull() ?: StandardUnit.PIECE
        }

        // Quantità e unità dai comandi già pronunciati
        val cmdQty = trailingCommand?.quantity ?: initialCommand?.quantity
        val cmdUnit = trailingCommand?.unit ?: initialCommand?.unit
        val resolvedUnit = cmdUnit ?: defaultUnit
        val incompatibleTurn1Unit = cmdQty != null && cmdQty.isFinite() && cmdQty > 0.0 &&
            cmdUnit != null && cmdUnit !in compatibleUnits
        val hasValidQuantity = cmdQty != null && cmdQty.isFinite() && cmdQty > 0.0 && resolvedUnit in compatibleUnits

        val finalQty = if (hasValidQuantity) cmdQty!! else 0.0
        val finalUnit = if (hasValidQuantity) resolvedUnit else defaultUnit

        // Marca
        val cmdBrand = trailingCommand?.brand ?: initialCommand?.brand
        val finalBrand = cmdBrand?.let { ProductNameNormalizer.capitalizeFirstWord(it) }?.ifBlank { null }
        val brandAddressed = !effectiveAttrs.hasBrand || !finalBrand.isNullOrBlank()

        // Variante (evita di duplicare una variante che coincide già col nome prodotto scelto)
        val cmdVariant = trailingCommand?.variant ?: initialCommand?.variant
        val cleanVariant = cmdVariant
            ?.let { ProductNameNormalizer.capitalizeFirstWord(it) }
            ?.ifBlank { null }
            ?.takeUnless { ProductNameNormalizer.normalize(it) == ProductNameNormalizer.normalize(product.name) }
        val variantAddressed = !effectiveAttrs.hasVariant || !cleanVariant.isNullOrBlank()

        // Conservazione (salta se il nome prodotto la specifica già es. "Pizza Surgelata", "Latte Fresco")
        val cmdCondition = trailingCommand?.condition ?: initialCommand?.condition
        val productHasInherentCondition = productNameAlreadySpecifiesCondition(
            product.name,
            effectiveAttrs.conditionOptions,
        )
        val matchedCondition = if (productHasInherentCondition) {
            null
        } else {
            cmdCondition?.let { matchConditionFromProduct(it, effectiveAttrs.conditionOptions) }
        }
        val conditionAddressed = !effectiveAttrs.hasCondition ||
            productHasInherentCondition ||
            !matchedCondition.isNullOrBlank()

        val initialized = snapshot.copy(
            selectedProduct = product,
            quantity = finalQty,
            unit = finalUnit,
            compatibleUnits = compatibleUnits,
            hasQuantityBeenAddressed = hasValidQuantity,
            brand = finalBrand,
            hasBrandBeenAddressed = brandAddressed,
            variant = cleanVariant,
            hasVariantBeenAddressed = variantAddressed,
            condition = matchedCondition,
            hasConditionBeenAddressed = conditionAddressed,
            productAttributes = effectiveAttrs,
            retryCountInCurrentStep = 0,
        )
        val next = advanceToNextStep(initialized)
        return if (incompatibleTurn1Unit && next.step is VoiceDialogStep.AskingQuantity) {
            next.copy(
                promptToSpeak = promptBuilder.incompatibleUnitPrompt(cmdUnit!!, compatibleUnits),
            )
        } else {
            next
        }
    }

    private suspend fun advanceToNextStep(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot {
        val product = snapshot.selectedProduct ?: return snapshot
        val attrs = snapshot.productAttributes ?: ProductAttribute.forLevel3(product.level3Id, product.level3Name.orEmpty())

        if (!snapshot.hasQuantityBeenAddressed) {
            return snapshot.copy(
                step = VoiceDialogStep.AskingQuantity(snapshot.compatibleUnits),
                retryCountInCurrentStep = 0,
                promptToSpeak = promptBuilder.askQuantityPrompt(product.name),
                shouldListenNext = true,
            )
        }

        if (!snapshot.hasBrandBeenAddressed && attrs.hasBrand) {
            return snapshot.copy(
                step = VoiceDialogStep.AskingBrand,
                retryCountInCurrentStep = 0,
                promptToSpeak = promptBuilder.askBrandPrompt(product.name),
                shouldListenNext = true,
            )
        }

        if (!snapshot.hasVariantBeenAddressed && attrs.hasVariant) {
            return snapshot.copy(
                step = VoiceDialogStep.AskingVariant,
                retryCountInCurrentStep = 0,
                promptToSpeak = promptBuilder.askVariantPrompt(),
                shouldListenNext = true,
            )
        }

        if (!snapshot.hasConditionBeenAddressed && attrs.hasCondition && attrs.conditionOptions.isNotEmpty()) {
            return snapshot.copy(
                step = VoiceDialogStep.AskingCondition(attrs.conditionOptions),
                retryCountInCurrentStep = 0,
                promptToSpeak = promptBuilder.askConditionPrompt(attrs.conditionOptions),
                shouldListenNext = true,
            )
        }

        // Passo finale: controlla duplicato attivo (Opzione A) prima della conferma
        val existing = resolveDuplicateUseCase.findActiveDuplicate(
            product = product,
            expression = snapshot.spokenQuery,
            brand = snapshot.brand,
            variant = snapshot.variant,
            condition = snapshot.condition,
        )
        if (existing != null) {
            val canSum = resolveDuplicateUseCase.canSum(existing, snapshot.quantity, snapshot.unit, snapshot.brand, snapshot.variant, snapshot.condition)
            return snapshot.copy(
                step = VoiceDialogStep.ResolvingDuplicate(
                    existingItem = existing,
                    canSum = canSum,
                ),
                retryCountInCurrentStep = 0,
                promptToSpeak = promptBuilder.resolveDuplicatePrompt(
                    productName = product.name,
                    existingItem = existing,
                    draftQuantity = snapshot.quantity,
                    draftUnit = snapshot.unit,
                    canSum = canSum,
                ),
                shouldListenNext = true,
            )
        }

        return snapshot.copy(
            step = VoiceDialogStep.ConfirmingSummary,
            retryCountInCurrentStep = 0,
            promptToSpeak = promptBuilder.confirmSummaryPrompt(
                product = product,
                quantity = snapshot.quantity,
                unit = snapshot.unit,
                brand = snapshot.brand,
                variant = snapshot.variant,
                condition = snapshot.condition,
            ),
            shouldListenNext = true,
        )
    }

    private suspend fun saveNewConfirmed(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot {
        val draft = snapshot.toDraft() ?: return cancelledSnapshot(snapshot)
        val result = resolveDuplicateUseCase.saveNew(draft)
        val savedItem = result.savedItem ?: return cancelledSnapshot(snapshot)
        val spoken = promptBuilder.savedConfirmationPrompt(result.action)
        return snapshot.copy(
            step = VoiceDialogStep.CompletedSaved(
                item = savedItem,
                action = result.action,
                spokenConfirmation = spoken,
            ),
            retryCountInCurrentStep = 0,
            promptToSpeak = spoken,
            shouldListenNext = false,
        )
    }

    private suspend fun saveDuplicateResolution(
        snapshot: VoiceDialogSnapshot,
        existingItem: ShoppingItem,
        option: ResolutionOption,
    ): VoiceDialogSnapshot {
        if (option == ResolutionOption.CANCEL) {
            return cancelledSnapshot(snapshot)
        }
        val draft = snapshot.toDraft() ?: return cancelledSnapshot(snapshot)
        val result = resolveDuplicateUseCase.resolveDuplicate(existingItem, draft, option)
        val savedItem = result.savedItem ?: return cancelledSnapshot(snapshot)
        val spoken = promptBuilder.savedConfirmationPrompt(result.action)
        return snapshot.copy(
            step = VoiceDialogStep.CompletedSaved(
                item = savedItem,
                action = result.action,
                spokenConfirmation = spoken,
            ),
            retryCountInCurrentStep = 0,
            promptToSpeak = spoken,
            shouldListenNext = false,
        )
    }

    private fun handleStepFailure(
        snapshot: VoiceDialogSnapshot,
        retryPrompt: String,
    ): VoiceDialogSnapshot {
        val activeStep = unwrapStep(snapshot.step)
        val nextRetryCount = snapshot.retryCountInCurrentStep + 1
        return if (nextRetryCount <= snapshot.maxRetriesPerStep) {
            snapshot.copy(
                step = activeStep,
                retryCountInCurrentStep = nextRetryCount,
                promptToSpeak = retryPrompt,
                shouldListenNext = true,
            )
        } else {
            val pausedPrompt = promptBuilder.retryPausedPrompt()
            snapshot.copy(
                step = VoiceDialogStep.RetryPaused(
                    pausedStep = activeStep,
                    reason = pausedPrompt,
                ),
                retryCountInCurrentStep = nextRetryCount,
                promptToSpeak = pausedPrompt,
                shouldListenNext = false,
            )
        }
    }

    private fun retryPromptForStep(
        snapshot: VoiceDialogSnapshot,
        step: VoiceDialogStep,
    ): String {
        val productName = snapshot.selectedProduct?.name.orEmpty()
        return when (step) {
            VoiceDialogStep.Idle,
            VoiceDialogStep.ListeningInitial,
            -> "Non ho sentito nulla. Dimmi quale prodotto vuoi aggiungere."

            is VoiceDialogStep.Disambiguating ->
                promptBuilder.disambiguationPrompt(step.query, step.candidates, isRetry = true)

            is VoiceDialogStep.AskingQuantity ->
                promptBuilder.askQuantityPrompt(productName, isRetry = true)

            VoiceDialogStep.AskingBrand ->
                promptBuilder.askBrandPrompt(productName, isRetry = true)

            VoiceDialogStep.AskingVariant ->
                promptBuilder.askVariantPrompt(isRetry = true)

            is VoiceDialogStep.AskingCondition ->
                promptBuilder.askConditionPrompt(step.options, isRetry = true)

            is VoiceDialogStep.ResolvingDuplicate ->
                promptBuilder.resolveDuplicatePrompt(
                    productName = productName,
                    existingItem = step.existingItem,
                    draftQuantity = snapshot.quantity,
                    draftUnit = snapshot.unit,
                    canSum = step.canSum,
                    isRetry = true,
                )

            VoiceDialogStep.ConfirmingSummary -> {
                val product = snapshot.selectedProduct
                if (product != null) {
                    promptBuilder.confirmSummaryPrompt(
                        product = product,
                        quantity = snapshot.quantity,
                        unit = snapshot.unit,
                        brand = snapshot.brand,
                        variant = snapshot.variant,
                        condition = snapshot.condition,
                        isRetry = true,
                    )
                } else {
                    "Confermi di aggiungere questo prodotto?"
                }
            }

            is VoiceDialogStep.RetryPaused,
            is VoiceDialogStep.HandoffManualNewProduct,
            is VoiceDialogStep.CompletedSaved,
            VoiceDialogStep.Cancelled,
            -> promptBuilder.retryPausedPrompt()
        }
    }

    private fun handoffFromCurrent(
        snapshot: VoiceDialogSnapshot,
        spokenPrompt: String? = null,
    ): VoiceDialogSnapshot {
        val nameRaw = snapshot.selectedProduct?.name
            ?: snapshot.spokenQuery
            ?: snapshot.initialCommand?.productName
            ?: ""
        val prefillName = ProductNameNormalizer.capitalizeFirstWord(nameRaw)
        val cmd = ParsedCommand(
            productName = prefillName,
            quantity = snapshot.quantity.takeIf { it > 0.0 } ?: snapshot.initialCommand?.quantity,
            unit = snapshot.unit.takeIf { snapshot.quantity > 0.0 } ?: snapshot.initialCommand?.unit,
            variant = snapshot.variant ?: snapshot.initialCommand?.variant,
            brand = snapshot.brand ?: snapshot.initialCommand?.brand,
            condition = snapshot.condition ?: snapshot.initialCommand?.condition,
        )
        return snapshot.copy(
            step = VoiceDialogStep.HandoffManualNewProduct(
                prefillName = prefillName,
                prefillCommand = cmd,
            ),
            promptToSpeak = spokenPrompt,
            shouldListenNext = false,
        )
    }

    private fun cancelledSnapshot(snapshot: VoiceDialogSnapshot): VoiceDialogSnapshot =
        snapshot.copy(
            step = VoiceDialogStep.Cancelled,
            promptToSpeak = null,
            shouldListenNext = false,
        )

    private fun unwrapStep(step: VoiceDialogStep): VoiceDialogStep =
        if (step is VoiceDialogStep.RetryPaused) step.pausedStep else step

    private fun VoiceDialogSnapshot.toDraft(): VoiceItemDraft? {
        val product = selectedProduct ?: return null
        return VoiceItemDraft(
            product = product,
            quantity = quantity,
            unit = unit,
            brand = brand,
            variant = variant,
            condition = condition,
            spokenExpression = spokenQuery ?: initialCommand?.productName ?: product.name,
        )
    }

    private fun productNameAlreadySpecifiesCondition(
        productName: String,
        options: List<String>,
    ): Boolean {
        val normName = ProductNameNormalizer.normalize(productName)
        return options.any { option ->
            val optStem = ProductNameNormalizer.normalize(option).take(5)
            optStem.length >= 4 && normName.contains(optStem)
        }
    }

    private fun matchConditionFromProduct(
        rawCondition: String,
        options: List<String>,
    ): String? {
        if (options.isEmpty()) return null
        val normCond = ProductNameNormalizer.normalize(rawCondition)
        val stem = normCond.take(5)
        return options.firstOrNull { opt ->
            val optNorm = ProductNameNormalizer.normalize(opt)
            optNorm == normCond || (stem.length >= 4 && optNorm.contains(stem))
        }
    }
}
