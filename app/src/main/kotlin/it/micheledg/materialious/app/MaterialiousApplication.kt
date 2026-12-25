package it.micheledg.materialious.app

import android.app.Application
import androidx.room.Room
import it.micheledg.materialious.BuildConfig
import it.micheledg.materialious.app.data.AppContainer
import it.micheledg.materialious.app.data.LocalPrefsRegistry
import it.micheledg.materialious.app.data.ProfileDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import it.micheledg.materialious.app.profiles.FileRegistryStorage
import it.micheledg.materialious.app.profiles.KeystoreSecretStore
import it.micheledg.materialious.app.profiles.ProfileRegistry
import it.micheledg.materialious.network.BackendClient
import java.io.File

class MaterialiousApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    private val prefs: LocalPrefsRegistry by lazy {
        LocalPrefsRegistry(File(filesDir, "local-settings"), CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }

    val container: AppContainer by lazy {
        val registry = ProfileRegistry(
            FileRegistryStorage(File(filesDir, "profiles.json")),
            KeystoreSecretStore(this),
        )
        AppContainer(
            registry,
            BackendClient.defaultHttpClient(),
            openDatabase = { id -> Room.databaseBuilder(this, ProfileDatabase::class.java, ProfileDatabase.fileName(id)).build() },
            openPrefs = prefs::get,
            homeCacheFile = { id -> File(cacheDir, "home/$id.json") },
            channelSnapshotFile = { id -> File(cacheDir, "channels/$id.json") },
            channelAvatarsFile = { id -> File(cacheDir, "home/$id.avatars.json") },
            accountFeedFile = { id -> File(cacheDir, "home/$id.feed.json") },
        )
    }

    val updates: UpdateController by lazy {
        UpdateController(getSharedPreferences("updates", MODE_PRIVATE), BuildConfig.VERSION_NAME)
    }

    val controller: AppController by lazy {
        AppController(container, onRemoved = { deleteDatabase(ProfileDatabase.fileName(it)); prefs.delete(it); File(cacheDir, "home/$it.json").delete(); File(cacheDir, "home/$it.avatars.json").delete(); File(cacheDir, "home/$it.feed.json").delete() })
    }
}
