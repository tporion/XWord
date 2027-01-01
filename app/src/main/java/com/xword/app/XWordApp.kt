package com.xword.app

import android.app.Application
import com.xword.app.data.OfflineDictDb
import com.xword.app.data.Prefs
import com.xword.app.data.VocabRepository
import com.xword.app.util.ReviewReminderManager
import com.xword.app.util.WordAudioPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class XWordApp : Application() {

    val dbMutex = Mutex()

    lateinit var prefs: Prefs
        private set

    lateinit var offlineDict: OfflineDictDb
        private set

    lateinit var vocabRepo: VocabRepository
        private set

    lateinit var audioPlayer: WordAudioPlayer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        offlineDict = OfflineDictDb(this)
        vocabRepo = VocabRepository(this)
        audioPlayer = WordAudioPlayer(this)

        ReviewReminderManager.ensureChannel(this)
        ReviewReminderManager.syncSchedule(this)

        appScope.launch {
            if (offlineDict.ensureReady() && !prefs.wordCasingMigratedV1) {
                try {
                    dbMutex.withLock {
                        vocabRepo.normalizeSavedWordCasings(offlineDict)
                        prefs.wordCasingMigratedV1 = true
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun speakWord(text: String, isSentence: Boolean = false, toggleIfActive: Boolean = true) {
        audioPlayer.speak(text, isSentence = isSentence, prefs = prefs, toggleIfActive = toggleIfActive)
    }

    fun prefetchAudio(text: String, isSentence: Boolean = true) {
        audioPlayer.prefetch(text, isSentence = isSentence, prefs = prefs)
    }

    fun stopAudio() {
        audioPlayer.stop()
    }

    companion object {
        @Volatile
        lateinit var instance: XWordApp
            private set
    }
}
