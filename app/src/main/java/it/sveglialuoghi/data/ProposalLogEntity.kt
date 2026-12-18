package it.sveglialuoghi.data

import androidx.room.Entity
import it.sveglialuoghi.domain.ProposalKey
import java.time.Instant

@Entity(tableName = "proposal_log", primaryKeys = ["alarmId", "ring"])
data class ProposalLogEntity(val alarmId: Long, val ring: Long)

fun ProposalLogEntity.toDomain() = ProposalKey(alarmId, Instant.ofEpochMilli(ring))
fun ProposalKey.toEntity() = ProposalLogEntity(alarmId, ring.toEpochMilli())
