package de.viva.training

import android.app.Application
import androidx.room.Room
import de.viva.training.data.TrainingRepository
import de.viva.training.data.local.VIVA_MIGRATION_1_2
import de.viva.training.data.local.VIVA_MIGRATION_2_3
import de.viva.training.data.local.VIVA_MIGRATION_3_4
import de.viva.training.data.local.VIVA_MIGRATION_4_5
import de.viva.training.data.local.VivaDatabase

class VivaApplication : Application() {
    val database: VivaDatabase by lazy {
        Room.databaseBuilder(this, VivaDatabase::class.java, "viva-training.db")
            .addMigrations(VIVA_MIGRATION_1_2, VIVA_MIGRATION_2_3, VIVA_MIGRATION_3_4, VIVA_MIGRATION_4_5)
            .build()
    }

    val repository: TrainingRepository by lazy { TrainingRepository(database) }
}
