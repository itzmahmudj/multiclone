package com.multiclone.app

import android.app.Application
import androidx.work.Configuration
import com.multiclone.app.updates.Journal

class MultiCloneApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration by lazy { Configuration.Builder().build() }
    internal val updates by lazy { Journal(this) }
}
