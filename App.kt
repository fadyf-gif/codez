package com.yuta4k.companion

import android.app.Application
import androidx.room.Room
import com.yuta4k.companion.data.AppDb
import com.yuta4k.companion.data.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
    }

    companion object {
        lateinit var app: App
            private set
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store by lazy { SecureStore(app) }
        val db by lazy { Room.databaseBuilder(app, AppDb::class.java, "downloads.db").build() }
        // Standard TLS validation (the original app trusts all certificates; we deliberately do not).
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }
        const val UA = "Yuta4KCompanion v1.0"
    }
}
