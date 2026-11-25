package com.example

import android.app.Application
import com.example.data.db.AppDatabase
import com.example.data.db.MacroRepository
import com.example.engine.InputDeviceMonitor
import com.example.engine.MacroEngine
import com.example.engine.ShortcutManager

class MacroRecorderApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.getInstance(this)
        val repository = MacroRepository(this, db.macroDao())
        val inputMonitor = InputDeviceMonitor(this)
        val shortcutManager = ShortcutManager(repository, inputMonitor)
        engineInstance = MacroEngine(this, repository, shortcutManager)
    }

    companion object {
        @Volatile
        private var engineInstance: MacroEngine? = null

        val engine: MacroEngine
            get() = engineInstance ?: throw IllegalStateException("Application not initialized")
    }
}
