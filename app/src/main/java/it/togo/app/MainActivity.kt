package it.togo.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import it.togo.app.data.voice.AndroidVoiceRecognitionGateway
import it.togo.app.presentation.activelist.ActiveListScreen
import it.togo.app.presentation.activelist.ActiveListViewModel
import it.togo.app.presentation.history.HistoryScreen
import it.togo.app.presentation.history.HistoryViewModel
import it.togo.app.presentation.rules.LearnedRulesScreen
import it.togo.app.presentation.rules.LearnedRulesViewModel
import it.togo.app.presentation.settings.SettingsScreen
import it.togo.app.presentation.settings.ImportListViewModel
import it.togo.app.presentation.settings.UserDataViewModel
import it.togo.app.presentation.voice.VoiceAssistantViewModel
import it.togo.app.ui.theme.TogoTheme
import it.togo.app.ui.theme.isSystemDarkTheme
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class MainActivity : ComponentActivity(), KoinComponent {

    private val viewModel: ActiveListViewModel by viewModel()
    private val voiceAssistantViewModel: VoiceAssistantViewModel by viewModel()
    private val learnedRulesViewModel: LearnedRulesViewModel by viewModel()
    private val historyViewModel: HistoryViewModel by viewModel()
    private val userDataViewModel: UserDataViewModel by viewModel()
    private val importListViewModel: ImportListViewModel by viewModel()
    private val voiceGateway: AndroidVoiceRecognitionGateway by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TogoTheme(darkTheme = isSystemDarkTheme()) {
                // Osservato solo per il back coordinato con il pager: la
                // pagina corrente vive nel ViewModel (AD-8).
                val activeListUiState by viewModel.uiState.collectAsState()
                AppNavigator(
                    onActiveListEvent = viewModel::onEvent,
                    activeListPage = activeListUiState.currentPage,
                    activeListContent = { onEvent ->
                        ActiveListScreen(
                            viewModel = viewModel,
                            voiceAssistantViewModel = voiceAssistantViewModel,
                            onEvent = onEvent,
                            voiceGateway = voiceGateway,
                        )
                    },
                    settingsContent = { onOpenLearnedRules, onOpenAbout, onBack ->
                        SettingsScreen(
                            onOpenLearnedRules = onOpenLearnedRules,
                            onOpenAbout = onOpenAbout,
                            onBack = onBack,
                            userDataViewModel = userDataViewModel,
                            importViewModel = importListViewModel,
                        )
                    },
                    learnedRulesContent = { onBack ->
                        LearnedRulesScreen(
                            viewModel = learnedRulesViewModel,
                            onBack = onBack,
                        )
                    },
                    historyContent = { onBack ->
                        HistoryScreen(
                            viewModel = historyViewModel,
                            onBack = onBack,
                        )
                    },
                )
            }
        }
    }
}
