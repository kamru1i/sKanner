package me.kamrulislam.skanner

import android.app.Application
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.opencv.android.OpenCVLoader

class SkannerApp : Application() {

    lateinit var container: AppContainer
        private set

    var openCvReady: Boolean = false
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        openCvReady = runCatching { OpenCVLoader.initLocal() }
            .onFailure { Log.e(TAG, "OpenCV native initialization failed", it) }
            .getOrDefault(false)
        Log.i(TAG, "OpenCV initialized: $openCvReady")

        appScope.launch {
            runCatching { container.repository.ensureDefaultFolders() }
        }
    }

    companion object {
        private const val TAG = "SkannerApp"
    }
}
