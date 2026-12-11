package io.github.pr0zak.avinoxsync.store

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface RideDao {
    @Query("SELECT * FROM rides WHERE serial = :serial AND ride_id = :rideId")
    suspend fun ride(serial: String, rideId: Long): RideRow?

    @Query("SELECT * FROM rides WHERE id = :id")
    suspend fun ride(id: Long): RideRow?

    @Query("SELECT * FROM rides ORDER BY start DESC")
    suspend fun rides(): List<RideRow>

    @Query("SELECT ride_id FROM rides")
    suspend fun rideIds(): List<Long>

    @Query("SELECT count(*) FROM rides")
    suspend fun count(): Int

    @Query("SELECT * FROM rides WHERE parser_version != :version")
    suspend fun ridesNotAt(version: Int): List<RideRow>

    @Insert
    suspend fun insert(ride: RideRow): Long

    @Update
    suspend fun update(ride: RideRow)

    @Query("SELECT * FROM raw_files WHERE sha256 = :sha")
    suspend fun raw(sha: String): RawFileRow?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRaw(raw: RawFileRow)

    @Query("SELECT * FROM raw_files WHERE uploaded_at IS NULL AND not_sent IS NULL ORDER BY received_at")
    suspend fun notUploaded(): List<RawFileRow>

    @Query("UPDATE raw_files SET not_sent = :why WHERE sha256 = :sha")
    suspend fun markNotSent(sha: String, why: String)

    /** Resend everything: after a server change or "Resend all rides". */
    @Query("UPDATE raw_files SET uploaded_at = NULL, not_sent = NULL")
    suspend fun clearUploads()

    @Query("UPDATE raw_files SET uploaded_at = :at WHERE sha256 = :sha")
    suspend fun markUploaded(sha: String, at: Long)

    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun meta(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMeta(row: MetaRow)

    @Query("DELETE FROM meta WHERE `key` = :key")
    suspend fun deleteMeta(key: String)
}
