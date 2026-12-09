package com.luckst4r.cardscanner.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class StatusCount(val status: ScanStatus, val count: Int)

@Dao
interface CardDao {
    @Insert
    suspend fun insert(card: ScannedCard): Long

    @Update
    suspend fun update(card: ScannedCard)

    @Query("DELETE FROM cards WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun get(id: Long): ScannedCard?

    /** Newest first, filtered by status and a free-text search on SKU, player and set. */
    @Query(
        """SELECT * FROM cards WHERE status IN (:statuses)
        AND (:query = '' OR sku LIKE '%' || :query || '%' OR playerName LIKE '%' || :query || '%'
             OR setName LIKE '%' || :query || '%' OR year = :query)
        ORDER BY id DESC LIMIT :limit"""
    )
    fun observe(statuses: List<ScanStatus>, query: String, limit: Int): Flow<List<ScannedCard>>

    @Query("SELECT status, COUNT(*) AS count FROM cards GROUP BY status")
    fun observeCounts(): Flow<List<StatusCount>>

    @Query("SELECT * FROM cards WHERE status = 'PENDING' ORDER BY id LIMIT :limit")
    suspend fun nextPending(limit: Int): List<ScannedCard>

    @Query("UPDATE cards SET status = 'PENDING', errorMessage = NULL WHERE status = 'ERROR'")
    suspend fun retryErrors(): Int

    @Query("SELECT MAX(slot) FROM cards WHERE boxNumber = :box")
    suspend fun maxSlot(box: Int): Int?

    @Query("SELECT * FROM cards WHERE backImage = '' ORDER BY id DESC LIMIT 1")
    suspend fun latestWithoutBack(): ScannedCard?

    @Query("SELECT * FROM cards ORDER BY id")
    suspend fun all(): List<ScannedCard>

    @Query("SELECT * FROM cards WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun page(afterId: Long, limit: Int): List<ScannedCard>

    /** Identified cards with a catalog id that have not been priced yet. */
    @Query(
        """SELECT * FROM cards WHERE priceDate = '' AND catalogCardId != ''
        AND status IN ('IDENTIFIED', 'CONFIRMED', 'NEEDS_REVIEW') ORDER BY id LIMIT :limit"""
    )
    suspend fun unpriced(limit: Int): List<ScannedCard>

    /** Clears prices so they are looked up again. */
    @Query("UPDATE cards SET priceDate = '' WHERE catalogCardId != ''")
    suspend fun clearPrices(): Int

    @Query("SELECT COUNT(*) FROM cards WHERE priceDate = '' AND catalogCardId != '' AND status IN ('IDENTIFIED', 'CONFIRMED', 'NEEDS_REVIEW')")
    fun observeUnpricedCount(): Flow<Int>

    @Query("SELECT * FROM cards ORDER BY id DESC LIMIT 1")
    suspend fun latest(): ScannedCard?
}
