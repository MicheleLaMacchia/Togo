package it.togo.app.di

import it.togo.app.data.voice.AndroidTextToSpeechGateway
import it.togo.app.data.voice.AndroidVoiceRecognitionGateway
import it.togo.app.data.voice.InAppSpeechRecognizerGateway
import it.togo.app.domain.category.CategoryAssigner
import it.togo.app.domain.category.CategoryCorrector
import it.togo.app.domain.parser.VoiceCommandParser
import it.togo.app.domain.usecase.AddActionUseCase
import it.togo.app.domain.usecase.AssignCanonicalCategoryUseCase
import it.togo.app.domain.usecase.CheckDuplicateActionUseCase
import it.togo.app.domain.usecase.CheckOffActionUseCase
import it.togo.app.domain.usecase.CorrectCategoryUseCase
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.usecase.CreateUserLevel3UseCase
import it.togo.app.domain.usecase.DeleteActionUseCase
import it.togo.app.domain.usecase.GetActionsUseCase
import it.togo.app.domain.usecase.LearnedRuleManager
import it.togo.app.domain.usecase.ParseVoiceCommandUseCase
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import it.togo.app.domain.usecase.UpdateActionUseCase
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.VoiceDialogEngine
import it.togo.app.domain.voice.VoicePromptBuilder
import it.togo.app.domain.voice.VoiceRecognitionGateway
import it.togo.app.domain.voice.VoiceTurnParser
import it.togo.app.domain.wizard.CategorySelectionWizard
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.module

val domainModule: Module = module {
    // Domain UseCases - Epic 3 (Catalogo & Risoluzione)
    single { CategoryAssigner(get(), get()) }
    single { CategoryCorrector(get()) }
    single { AssignCanonicalCategoryUseCase(get()) }
    single { CorrectCategoryUseCase(get(), get()) }
    single { LearnedRuleManager(get()) }

    // Domain Wizard (Story 3.7) - Categorizzazione prodotto sconosciuto
    single { CategorySelectionWizard(get()) }
    single { CreateCanonicalProductUseCase(get()) }
    single { CreateUserLevel3UseCase(get()) }

    // Voice Recognition (Story 4.1) - Gateway disaccoppiato da Activity
    single { AndroidVoiceRecognitionGateway() } bind VoiceRecognitionGateway::class
    single { AndroidTextToSpeechGateway(androidContext()) } bind TextToSpeechGateway::class
    single {
        InAppSpeechRecognizerGateway(
            context = androidContext(),
            fallbackGateway = get<AndroidVoiceRecognitionGateway>(),
        )
    } bind ConversationalVoiceGateway::class

    // Voice Parsing (Story 4.3) - Parser comandi vocali
    single { VoiceCommandParser() }
    single { ParseVoiceCommandUseCase(get()) }
    single { ResolveVoiceProductUseCase(get()) }
    single {
        ResolveShoppingItemDuplicateUseCase(
            shoppingListRepository = get(),
            userAttributeRepository = getOrNull(),
            assignCanonicalCategoryUseCase = getOrNull(),
        )
    }
    single { VoiceTurnParser(get()) }
    single { VoicePromptBuilder() }
    single {
        VoiceDialogEngine(
            commandParser = get(),
            resolveVoiceProductUseCase = get(),
            resolveDuplicateUseCase = get(),
            turnParser = get(),
            promptBuilder = get(),
        )
    }

    // Domain UseCases - Epic 8 (Cose da fare)
    single { CheckDuplicateActionUseCase(get()) }
    single { AddActionUseCase(get(), get()) }
    single { UpdateActionUseCase(get(), get()) }
    single { DeleteActionUseCase(get()) }
    single { CheckOffActionUseCase(get()) }
    single { GetActionsUseCase(get()) }

    // Domain UseCases - Epic 2 (Lista Attiva) - placeholder
    // factory { AddShoppingItemUseCase(get()) }
    // factory { CheckOffItemUseCase(get()) }
    // factory { CheckoutShoppingListUseCase(get()) }
    // factory { ShareActiveListUseCase(get()) }
    // factory { DetectDuplicateUseCase(get()) }
    // factory { ResolveDuplicateUseCase(get()) }

    // Domain services (pure Kotlin, no Android dependencies)
    // single { VoiceCommandParser() }
    // single { UnitNormalizer() }
}