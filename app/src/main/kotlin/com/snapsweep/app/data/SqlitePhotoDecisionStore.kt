package com.snapsweep.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.snapsweep.app.domain.DecisionStatus
import com.snapsweep.app.domain.PhotoDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SqlitePhotoDecisionStore(context: Context) : PhotoDecisionStore {

    private val helper = DecisionDbHelper(context.applicationContext)

    override suspend fun getAllDecisions(): List<PhotoDecision> = withContext(Dispatchers.IO) {
        val db = helper.readableDatabase
        val result = ArrayList<PhotoDecision>()
        db.query(
            TABLE_DECISIONS,
            arrayOf(COL_MEDIA_ID, COL_STATUS, COL_IN_CURRENT_BATCH, COL_DECIDED_AT),
            null,
            null,
            null,
            null,
            "$COL_DECIDED_AT DESC",
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(COL_MEDIA_ID)
            val statusIdx = cursor.getColumnIndexOrThrow(COL_STATUS)
            val batchIdx = cursor.getColumnIndexOrThrow(COL_IN_CURRENT_BATCH)
            val timeIdx = cursor.getColumnIndexOrThrow(COL_DECIDED_AT)
            while (cursor.moveToNext()) {
                val status = runCatching {
                    DecisionStatus.valueOf(cursor.getString(statusIdx))
                }.getOrDefault(DecisionStatus.KEPT)
                result.add(
                    PhotoDecision(
                        mediaId = cursor.getLong(idIdx),
                        status = status,
                        inCurrentBatch = cursor.getInt(batchIdx) == 1,
                        decidedAt = cursor.getLong(timeIdx),
                    ),
                )
            }
        }
        result
    }

    override suspend fun getCurrentBatchDecisions(): List<PhotoDecision> = withContext(Dispatchers.IO) {
        val db = helper.readableDatabase
        val result = ArrayList<PhotoDecision>()
        db.query(
            TABLE_DECISIONS,
            arrayOf(COL_MEDIA_ID, COL_STATUS, COL_IN_CURRENT_BATCH, COL_DECIDED_AT),
            "$COL_IN_CURRENT_BATCH = 1",
            null,
            null,
            null,
            "$COL_DECIDED_AT DESC",
        ).use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(COL_MEDIA_ID)
            val statusIdx = cursor.getColumnIndexOrThrow(COL_STATUS)
            val batchIdx = cursor.getColumnIndexOrThrow(COL_IN_CURRENT_BATCH)
            val timeIdx = cursor.getColumnIndexOrThrow(COL_DECIDED_AT)
            while (cursor.moveToNext()) {
                val status = runCatching {
                    DecisionStatus.valueOf(cursor.getString(statusIdx))
                }.getOrDefault(DecisionStatus.KEPT)
                result.add(
                    PhotoDecision(
                        mediaId = cursor.getLong(idIdx),
                        status = status,
                        inCurrentBatch = cursor.getInt(batchIdx) == 1,
                        decidedAt = cursor.getLong(timeIdx),
                    ),
                )
            }
        }
        result
    }

    override suspend fun recordDecision(decision: PhotoDecision) {
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            val values = ContentValues().apply {
                put(COL_MEDIA_ID, decision.mediaId)
                put(COL_STATUS, decision.status.name)
                put(COL_IN_CURRENT_BATCH, if (decision.inCurrentBatch) 1 else 0)
                put(COL_DECIDED_AT, decision.decidedAt)
            }
            db.insertWithOnConflict(TABLE_DECISIONS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    override suspend fun deleteDecision(mediaId: Long) {
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            db.delete(TABLE_DECISIONS, "$COL_MEDIA_ID = ?", arrayOf(mediaId.toString()))
        }
    }

    override suspend fun deleteDecisions(mediaIds: Collection<Long>) {
        if (mediaIds.isEmpty()) return
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                deleteIdsInTransaction(db, mediaIds)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    override suspend fun finalizeCurrentBatch(
        trashedIds: Collection<Long>,
        rescuedIds: Collection<Long>,
    ) {
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                if (trashedIds.isNotEmpty()) {
                    deleteIdsInTransaction(db, trashedIds)
                }
                if (rescuedIds.isNotEmpty()) {
                    val values = ContentValues().apply {
                        put(COL_STATUS, DecisionStatus.KEPT.name)
                        put(COL_IN_CURRENT_BATCH, 0)
                    }
                    rescuedIds.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
                        val placeholders = chunk.joinToString(",") { "?" }
                        db.update(
                            TABLE_DECISIONS,
                            values,
                            "$COL_MEDIA_ID IN ($placeholders)",
                            chunk.map { it.toString() }.toTypedArray(),
                        )
                    }
                }
                val clearBatchValues = ContentValues().apply {
                    put(COL_IN_CURRENT_BATCH, 0)
                }
                db.update(
                    TABLE_DECISIONS,
                    clearBatchValues,
                    "$COL_IN_CURRENT_BATCH = 1",
                    null,
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    override suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            val db = helper.writableDatabase
            db.delete(TABLE_DECISIONS, null, null)
        }
    }

    private fun deleteIdsInTransaction(db: SQLiteDatabase, ids: Collection<Long>) {
        ids.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            db.delete(
                TABLE_DECISIONS,
                "$COL_MEDIA_ID IN ($placeholders)",
                chunk.map { it.toString() }.toTypedArray(),
            )
        }
    }

    private class DecisionDbHelper(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE_DECISIONS (
                    $COL_MEDIA_ID INTEGER PRIMARY KEY,
                    $COL_STATUS TEXT NOT NULL,
                    $COL_IN_CURRENT_BATCH INTEGER NOT NULL DEFAULT 0,
                    $COL_DECIDED_AT INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX idx_decisions_batch ON $TABLE_DECISIONS ($COL_IN_CURRENT_BATCH, $COL_DECIDED_AT)",
            )
            db.execSQL(
                "CREATE INDEX idx_decisions_status ON $TABLE_DECISIONS ($COL_STATUS)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    companion object {
        private const val DB_NAME = "snapsweep.db"
        private const val DB_VERSION = 1
        private const val TABLE_DECISIONS = "photo_decisions"
        private const val COL_MEDIA_ID = "media_id"
        private const val COL_STATUS = "status"
        private const val COL_IN_CURRENT_BATCH = "in_current_batch"
        private const val COL_DECIDED_AT = "decided_at"
        private const val SQLITE_BIND_CHUNK_SIZE = 400
    }
}
