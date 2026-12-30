package de.viva.training

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.viva.training.data.TrainingRepository
import de.viva.training.data.local.VivaDatabase
import de.viva.training.timer.TimerCommander
import de.viva.training.timer.TimerIdentity
import de.viva.training.timer.TimerMode
import de.viva.training.viewmodel.HomeViewModel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

@RunWith(AndroidJUnit4::class)
class ImportDraftRotationInstrumentedTest {
    @Test
    fun grosserEntwurfUeberstehtViewModelRotationAberNichtProzessneustart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        val repository = TrainingRepository(database)
        val factory = viewModelFactory {
            initializer { HomeViewModel(repository, DraftNoOpCommander()) }
        }
        val rotationStore = ViewModelStore()
        val first = ViewModelProvider(rotationStore, factory)[HomeViewModel::class.java]
        val processStore = ViewModelStore()
        var afterProcess: HomeViewModel? = null
        try {
            // Bewusst kein Compose-Textfeld: Riesige Semantik-/IME-Daten würden den Test selbst Speicher kosten.
            val draft = "x".repeat(1_500_000)
            first.updateImportDraft(draft)

            // Dieselbe ViewModelStore wie bei einem Activity-Recreate durch Rotation.
            val rotated = ViewModelProvider(rotationStore, factory)[HomeViewModel::class.java]
            assertSame(first, rotated)
            assertEquals(draft, rotated.ui.value.importDraft)

            // Ein neuer Store modelliert Prozessneustart: Der Entwurf muss bewusst leer sein.
            afterProcess = ViewModelProvider(processStore, factory)[HomeViewModel::class.java]
            assertNotSame(first, afterProcess)
            assertEquals("", afterProcess.ui.value.importDraft)
        } finally {
            runBlocking {
                first.viewModelScope.coroutineContext.job.cancelAndJoin()
                afterProcess?.viewModelScope?.coroutineContext?.job?.cancelAndJoin()
            }
            rotationStore.clear()
            processStore.clear()
            database.close()
        }
    }
}

private class DraftNoOpCommander : TimerCommander {
    override fun start(
        sessionId: String,
        planRevision: Long,
        timerId: String,
        mode: TimerMode,
        durationSeconds: Int,
        expectedIdentity: TimerIdentity?
    ) = Unit

    override fun pause(identity: TimerIdentity) = Unit
    override fun resume(identity: TimerIdentity) = Unit
    override fun skip(identity: TimerIdentity) = Unit
    override fun addSeconds(identity: TimerIdentity, seconds: Int) = Unit
    override fun restore() = Unit
    override fun testFeedback() = Unit
}
