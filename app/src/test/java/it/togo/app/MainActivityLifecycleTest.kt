package it.togo.app

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.test.core.app.ApplicationProvider
import it.togo.app.data.database.TogoDatabase
import it.togo.app.data.voice.AndroidVoiceRecognitionGateway
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.TextToSpeechGateway
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityLifecycleTest {

    @After
    fun tearDown() {
        runCatching {
            val koin = GlobalContext.getOrNull()
            koin?.getOrNull<TextToSpeechGateway>()?.shutdown()
            koin?.getOrNull<ConversationalVoiceGateway>()?.destroy()
            koin?.getOrNull<AndroidVoiceRecognitionGateway>()?.apply {
                reset()
                unregisterLauncher()
            }
        }
        runCatching {
            val instanceField = TogoDatabase::class.java.getDeclaredField("INSTANCE")
            instanceField.isAccessible = true
            val existing = instanceField.get(null) as? TogoDatabase
            existing?.close()
            instanceField.set(null, null)
        }
        runCatching {
            ApplicationProvider.getApplicationContext<Context>().deleteDatabase("togo.db")
        }
        stopKoin()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `tutti i ViewModel della MainActivity usano ViewModelStore e sopravvivono a recreate`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activityBefore = controller.get()

        val delegateFields = listOf(
            "viewModel\$delegate",
            "voiceAssistantViewModel\$delegate",
            "learnedRulesViewModel\$delegate",
            "historyViewModel\$delegate",
            "userDataViewModel\$delegate",
            "importListViewModel\$delegate",
        )
        val instancesBefore = delegateFields.associateWith { fieldName ->
            readLazyViewModel(activityBefore, fieldName)
        }
        val keysBefore = activityBefore.viewModelStore.keys().toSet()

        val expectedViewModels = listOf(
            "ActiveListViewModel",
            "VoiceAssistantViewModel",
            "LearnedRulesViewModel",
            "HistoryViewModel",
            "UserDataViewModel",
            "ImportListViewModel",
        )
        expectedViewModels.forEach { vmName ->
            assertTrue(
                "$vmName deve essere registrato nel ViewModelStore della Activity (keys=$keysBefore)",
                keysBefore.any { it.contains(vmName) },
            )
        }

        controller.recreate()

        val activityAfter = controller.get()
        delegateFields.forEach { fieldName ->
            val before = instancesBefore.getValue(fieldName)
            val after = readLazyViewModel(activityAfter, fieldName)
            assertSame(
                "$fieldName deve mantenere la stessa istanza dopo ricreazione",
                before,
                after,
            )
        }

        controller.pause().stop().destroy()
    }

    private fun readLazyViewModel(activity: MainActivity, delegateFieldName: String): ViewModel {
        val field = MainActivity::class.java.getDeclaredField(delegateFieldName)
        field.isAccessible = true
        val lazy = field.get(activity) as Lazy<*>
        return lazy.value as ViewModel
    }
}
