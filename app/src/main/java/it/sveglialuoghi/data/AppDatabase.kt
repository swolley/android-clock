package it.sveglialuoghi.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [AlarmEntity::class, PlaceEntity::class, ProposalLogEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao
    abstract fun placeDao(): PlaceDao
    abstract fun proposalLogDao(): ProposalLogDao
}
