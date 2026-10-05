package dev.sumarok.hermeswear

import android.app.Application

class HermesApplication : Application() {
    val runtime: HermesRuntime by lazy { HermesRuntime(this) }
}
