package com.am24.packmybag

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.am24.packmybag.data.auth.AuthApi
import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.auth.KeystoreRefreshTokenStore
import com.am24.packmybag.data.market.AssetCatalogRepositoryImpl
import com.am24.packmybag.data.market.MarketQuotesRepository
import com.am24.packmybag.data.market.MarketQuotesWebSocketClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class PackMyBagApplication : Application(), DefaultLifecycleObserver {
    internal val api by lazy { AuthApi(BuildConfig.AUTH_BASE_URL, BuildConfig.DEBUG) }
    internal val authRepository by lazy {
        AuthRepositoryImpl(
            api,
            KeystoreRefreshTokenStore(this, BuildConfig.AUTH_BASE_URL),
            SystemClock::elapsedRealtime,
        )
    }
    internal val assetCatalog by lazy { AssetCatalogRepositoryImpl(api.http, authRepository) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val marketQuotes by lazy {
        MarketQuotesRepository(
            scope,
            authRepository,
            MarketQuotesWebSocketClient(BuildConfig.AUTH_BASE_URL, BuildConfig.DEBUG),
        )
    }
    private var foreground = false
    private var marketSession: String? = null

    override fun onCreate() {
        super<Application>.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        foreground = true
        updateMarketConnection()
    }

    override fun onStop(owner: LifecycleOwner) {
        foreground = false
        marketQuotes.stop()
    }

    internal fun setMarketSession(session: String?) {
        marketSession = session
        updateMarketConnection()
    }

    private fun updateMarketConnection() {
        val session = marketSession
        if (foreground && session != null) marketQuotes.start(session)
        else marketQuotes.stop()
    }
}
