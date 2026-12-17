package `in`.caffeinelabs.cassettecat

import `in`.caffeinelabs.cassettecat.data.library.PlaylistRepository
import `in`.caffeinelabs.cassettecat.data.ResetSettings
import android.app.Application
import `in`.caffeinelabs.cassettecat.data.device.listDesktopInOutputSwitcher
import `in`.caffeinelabs.cassettecat.data.diagnostics.CrashLogRepository
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.CertificatePinRepository
import `in`.caffeinelabs.cassettecat.data.streaming.blackoutActive
import `in`.caffeinelabs.cassettecat.data.streaming.pinnedHostnameVerifier
import `in`.caffeinelabs.cassettecat.data.streaming.tofuSslSocketFactory
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.streaming.StreamQuality
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import `in`.caffeinelabs.cassettecat.data.stats.scheduleListeningNotifications
import `in`.caffeinelabs.cassettecat.data.streaming.RemoteAlbumArtLoader
import `in`.caffeinelabs.cassettecat.data.device.giveThisInstallItsId
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicApiClient

class CassetteCatApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before any settings are read, as that is when a damaged file is found.
        ResetSettings.file = java.io.File(noBackupFilesDir, "reset_settings")
        SubsonicApiClient.nameThisInstall(this)
        giveThisInstallItsId(this)
        CrashLogRepository(this).install()
        HttpsURLConnection.setDefaultSSLSocketFactory(tofuSslSocketFactory)
        HttpsURLConnection.setDefaultHostnameVerifier(pinnedHostnameVerifier)
        runBlocking { CertificatePinRepository(this@CassetteCatApplication).loadIntoMemory() }
        // Read before anything can make a request, then kept in step with the setting.
        val blackout = ServiceSettingsRepository(this).settings.map { it.offlineBlackoutMode }
        blackoutActive = runBlocking { blackout.first() }
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            blackout.collect {
                blackoutActive = it
                ServerAddresses.checkAgain()
            }
        }
        listDesktopInOutputSwitcher(this)
        scheduleListeningNotifications(this)
        ServerAddresses.start(this)
        RemoteAlbumArtLoader.diskDir = java.io.File(cacheDir, "server_covers")
        CoroutineScope(Dispatchers.IO).launch { RemoteAlbumArtLoader.trimSaved() }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { runCatching { PlaylistRepository(this@CassetteCatApplication).deleteUnusedCovers() } }
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            AppPreferencesRepository(this@CassetteCatApplication).preferences.collect {
                StreamQuality.wifiKbps = it.streamQualityWifiKbps
                StreamQuality.mobileKbps = it.streamQualityMobileKbps
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        `in`.caffeinelabs.cassettecat.ui.components.trimAlbumArtCaches(this, level)
        `in`.caffeinelabs.cassettecat.ui.components.trimArtistImageCaches(level)
        `in`.caffeinelabs.cassettecat.ui.components.trimPlaylistCovers(level)
        `in`.caffeinelabs.cassettecat.data.library.CoverArtArchiveClient.getInstance().trim(level)
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        `in`.caffeinelabs.cassettecat.ui.components.trimAlbumArtCaches(this, android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        `in`.caffeinelabs.cassettecat.ui.components.trimArtistImageCaches(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }
}
