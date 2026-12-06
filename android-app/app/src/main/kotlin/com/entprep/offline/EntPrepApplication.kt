package com.entprep.offline

import android.app.Application
import com.entprep.offline.data.local.EntDatabase
import com.entprep.offline.data.local.SettingsRepository
import com.entprep.offline.data.local.settingsDataStore
import com.entprep.offline.data.repository.EntRepository

class EntPrepApplication : Application() {
  val database: EntDatabase by lazy { EntDatabase.getInstance(this) }
  val settingsRepository: SettingsRepository by lazy { SettingsRepository(applicationContext.settingsDataStore) }
  val repository: EntRepository by lazy { EntRepository(this, database, settingsRepository) }
}
