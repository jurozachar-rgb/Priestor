package sk.kvz.priestor

import android.app.Application
import sk.kvz.priestor.reminders.Reminders
import sk.kvz.priestor.sync.IdleCheck
import sk.kvz.priestor.sync.NewTaskAlerts

class PriestorApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Reminders.createChannel(this)
        NewTaskAlerts.createChannel(this)
        Reminders.schedulePeriodic(this)
        IdleCheck.schedule(this)
    }
}
