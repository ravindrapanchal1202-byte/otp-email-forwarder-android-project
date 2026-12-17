package com.smsforwarder.app

import android.app.Application
import com.smsforwarder.app.forwarding.ForwardingEngine

class SmsForwarderApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // Initialize application-level singletons safely
        ForwardingEngine.getInstance(this).refreshState()
    }
}
