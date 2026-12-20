package sk.miband.navigator

import android.app.Application

class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // NavGraph.wearSdkFactory = { ctx -> XiaomiWearSdkImpl(ctx) }  // po pridaní .aar do app/libs
    }
}
