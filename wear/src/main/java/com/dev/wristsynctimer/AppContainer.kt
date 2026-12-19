package com.dev.wristsynctimer

import android.content.Context

/**
 * Manual dependency injection container for the Wear OS (`:wear`) module.
 *
 * Dependencies (Room database, timer engine, Wear OS Data Layer clients, repositories)
 * are wired here in subsequent milestones.
 */
interface AppContainer {
    val applicationContext: Context
}

class DefaultAppContainer(context: Context) : AppContainer {
    override val applicationContext: Context = context.applicationContext
}
