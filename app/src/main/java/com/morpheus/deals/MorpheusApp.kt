package com.morpheus.deals

import android.app.Application
import com.morpheus.deals.data.Repo
import com.morpheus.deals.work.DailyCheckWorker
import com.morpheus.deals.work.Notifier

class MorpheusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        Notifier.ensureChannels(this)
        DailyCheckWorker.schedule(this, Repo.state.value.settings.checkHour)
    }
}
