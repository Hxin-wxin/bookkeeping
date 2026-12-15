package com.yoga.bookkeeping

import android.app.Application
import com.yoga.bookkeeping.data.LedgerRepository
import com.yoga.bookkeeping.notify.NightlyNotifier

class BookkeepingApplication : Application() {
    val repository: LedgerRepository by lazy { LedgerRepository(this) }

    override fun onCreate() {
        super.onCreate()
        NightlyNotifier.ensureChannels(this)
    }
}
