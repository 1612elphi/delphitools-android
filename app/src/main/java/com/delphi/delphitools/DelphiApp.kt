package com.delphi.delphitools

import android.app.Application
import com.delphi.delphitools.settings.AppSettings

class DelphiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSettings.attach(this)
    }
}
