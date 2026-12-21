package it.sveglialuoghi.data

import androidx.room.withTransaction
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.ProposalKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

class AlarmRepository(private val db: AppDatabase) {
    private val alarmDao = db.alarmDao()
    private val placeDao = db.placeDao()
    private val logDao = db.proposalLogDao()

    fun alarms(): Flow<List<Alarm>> = alarmDao.observeAll().map { l -> l.map { it.toDomain() } }
    suspend fun allAlarms(): List<Alarm> = alarmDao.getAll().map { it.toDomain() }
    suspend fun get(id: Long): Alarm? = alarmDao.get(id)?.toDomain()

    /** Inserts when `alarm.id == 0`, otherwise replaces. Returns the row id. */
    suspend fun upsert(alarm: Alarm): Long = alarmDao.upsert(alarm.toEntity())
    suspend fun delete(id: Long) = alarmDao.delete(id)

    /** Atomic read-modify-write. Returns the stored result, or null if [id] does not exist. */
    suspend fun update(id: Long, transform: (Alarm) -> Alarm): Alarm? = db.withTransaction {
        val current = alarmDao.get(id)?.toDomain() ?: return@withTransaction null
        transform(current).copy(id = id).also { if (it != current) alarmDao.upsert(it.toEntity()) }
    }

    /** Atomic read-modify-write of every alarm; only the changed ones are written. */
    suspend fun updateAll(transform: (Alarm) -> Alarm) = db.withTransaction {
        for (current in alarmDao.getAll().map { it.toDomain() }) {
            val updated = transform(current).copy(id = current.id)
            if (updated != current) alarmDao.upsert(updated.toEntity())
        }
    }

    fun places(): Flow<List<Place>> = placeDao.observeAll().map { l -> l.map { it.toDomain() } }
    suspend fun allPlaces(): List<Place> = placeDao.getAll().map { it.toDomain() }
    suspend fun upsertPlace(p: Place): Long = placeDao.upsert(p.toEntity())

    /**
     * Deletes the place and, in the same transaction, unlinks its alarms: each is stored as
     * [unlink] returns it, with no place.
     */
    suspend fun deletePlace(id: Long, unlink: (Alarm) -> Alarm = { it }) = db.withTransaction {
        for (alarm in alarmDao.getAll().map { it.toDomain() }.filter { it.placeId == id }) {
            alarmDao.upsert(unlink(alarm).copy(id = alarm.id, placeId = null).toEntity())
        }
        placeDao.delete(id)
    }

    suspend fun proposedKeys(): Set<ProposalKey> = logDao.getAll().map { it.toDomain() }.toSet()
    suspend fun markProposed(key: ProposalKey) = logDao.insert(key.toEntity())
    suspend fun pruneProposals(before: Instant) = logDao.pruneBefore(before.toEpochMilli())
}
