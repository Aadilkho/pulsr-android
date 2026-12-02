package app.pulsr.android.data

import app.pulsr.android.model.*
import java.io.*
import java.time.Instant
import java.time.LocalDate

/**
 * On-disk cache of [RawDay]s so a launch only re-reads the last few days from Health Connect.
 * Compact binary format (90 days of minute heart rate ≈ 1 MB). Bump [VERSION] when the layout changes.
 */
class DayCache(private val file: File) {
    private companion object { const val VERSION = 2 }

    fun read(): Map<LocalDate, RawDay> = runCatching {
        DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
            if (input.readInt() != VERSION) return emptyMap()
            val n = input.readInt()
            (0 until n).associate { input.readDay().let { it.date to it } }
        }
    }.getOrDefault(emptyMap())

    fun write(days: Collection<RawDay>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { out ->
            out.writeInt(VERSION)
            out.writeInt(days.size)
            days.forEach { out.writeDay(it) }
        }
        tmp.renameTo(file)
    }

    fun clear() { file.delete() }

    private fun DataOutputStream.writeOpt(v: Double?) {
        writeBoolean(v != null); if (v != null) writeDouble(v)
    }

    private fun DataInputStream.readOpt(): Double? = if (readBoolean()) readDouble() else null

    private fun DataOutputStream.writeDay(d: RawDay) {
        writeLong(d.date.toEpochDay())
        val segs = d.sleep?.segments.orEmpty()
        writeInt(segs.size)
        segs.forEach { writeByte(it.stage.ordinal); writeLong(it.start.toEpochMilli()); writeLong(it.end.toEpochMilli()) }
        writeOpt(d.hrv); writeOpt(d.restingHR); writeOpt(d.respiratoryRate); writeOpt(d.skinTemperature); writeOpt(d.spo2); writeOpt(d.vo2Max)
        writeInt(d.heartRate.size)
        d.heartRate.forEach { writeInt((it.time.epochSecond / 60).toInt()); writeFloat(it.bpm.toFloat()) }
        writeDouble(d.steps); writeDouble(d.activeEnergy)
        writeInt(d.workouts.size)
        d.workouts.forEach { writeUTF(it.id); writeUTF(it.name); writeLong(it.start.toEpochMilli()); writeLong(it.end.toEpochMilli()); writeBoolean(it.isStrength); writeUTF(it.source) }
    }

    private fun DataInputStream.readDay(): RawDay {
        val date = LocalDate.ofEpochDay(readLong())
        val segs = (0 until readInt()).map {
            SleepSegment(SleepStage.entries[readByte().toInt()], Instant.ofEpochMilli(readLong()), Instant.ofEpochMilli(readLong()))
        }
        val hrv = readOpt(); val rhr = readOpt(); val resp = readOpt(); val temp = readOpt(); val spo2 = readOpt(); val vo2 = readOpt()
        val hr = (0 until readInt()).map { HeartRatePoint(Instant.ofEpochSecond(readInt() * 60L), readFloat().toDouble()) }
        val steps = readDouble(); val energy = readDouble()
        val workouts = (0 until readInt()).map {
            WorkoutSummary(readUTF(), readUTF(), Instant.ofEpochMilli(readLong()), Instant.ofEpochMilli(readLong()), readBoolean(), source = readUTF())
        }
        return RawDay(
            date = date, sleep = segs.takeIf { it.isNotEmpty() }?.let { SleepSession(it) },
            hrv = hrv, restingHR = rhr, respiratoryRate = resp, skinTemperature = temp, spo2 = spo2, vo2Max = vo2,
            heartRate = hr, steps = steps, activeEnergy = energy, workouts = workouts,
        )
    }
}
