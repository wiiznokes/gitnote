package io.github.wiiznokes.gitnote

import android.app.Application
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

const val TAG = "MyApp (Application)"

class MyApp : Application() {

    companion object {
        lateinit var appModule: AppModule
    }

    private val scope = MainScope()
    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate")

        appModule = AppModuleImpl(this)


        // Must not run on the main thread: the UI reads the preferences with runBlocking,
        // which would deadlock with a first read of the DataStore suspended on the main thread.
        scope.launch(Dispatchers.IO) {
            appModule.appPreferences.preload()
        }
    }
}