package sk.miband.navigator

import android.app.Application
import android.content.Context
import sk.miband.navigator.bridge.LoopbackWearSdk
import sk.miband.navigator.bridge.WearSdk
import sk.miband.navigator.service.NavGraph

class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NavGraph.wearSdkFactory = { ctx -> createWearSdk(ctx) }
    }

    companion object {
        /** Reálne SDK, ak je skompilované (src/xiaomi), inak simulovaný náramok. */
        fun createWearSdk(ctx: Context): WearSdk =
            if (BuildConfig.HAS_XIAOMI_SDK) {
                Class.forName("sk.miband.navigator.bridge.XiaomiWearSdkImpl")
                    .getConstructor(Context::class.java).newInstance(ctx) as WearSdk
            } else LoopbackWearSdk()

        val usingRealBand: Boolean get() = BuildConfig.HAS_XIAOMI_SDK
    }
}
