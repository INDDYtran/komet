package de.komet.chat

import android.app.Application
import android.content.Context
import androidx.room.Room
import de.komet.chat.data.AppDatabase
import de.komet.chat.data.SecretStore
import de.komet.chat.data.SettingsStore
import de.komet.chat.llm.LocalEngine
import de.komet.chat.llm.ModelDownloader
import de.komet.chat.util.Diag

class KometApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        Diag.installCrashHandler(this)
        Diag.log("App", "Komet gestartet")
    }
}

/** Hand-rolled dependency container; the app is small enough to skip Hilt. */
class AppGraph(context: Context) {
    private val appContext = context.applicationContext

    val db: AppDatabase = Room.databaseBuilder(appContext, AppDatabase::class.java, "komet.db")
        .fallbackToDestructiveMigration()
        .build()

    val settings = SettingsStore(appContext)
    val secrets = SecretStore(appContext)
    val downloader = ModelDownloader(appContext)
    val localEngine = LocalEngine(appContext)
}
