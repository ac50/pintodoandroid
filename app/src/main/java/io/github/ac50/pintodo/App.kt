package io.github.ac50.pintodo

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

class App : Application() {
    lateinit var model: Model

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        model = Model(this)
    }
}

/** The one [Model] of the process. */
val Context.model: Model get() = (applicationContext as App).model

/** Opens [MainActivity]. */
fun Context.openAppIntent(): PendingIntent =
    PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
