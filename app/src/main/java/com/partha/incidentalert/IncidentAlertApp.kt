package com.partha.incidentalert

import android.app.Application
import com.partha.incidentalert.buzzer.Buzzer

class IncidentAlertApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Buzzer.createChannel(this)
    }
}
