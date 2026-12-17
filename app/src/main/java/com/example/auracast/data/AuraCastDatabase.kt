package com.example.auracast.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.auracast.protocol.TransportMode
import com.example.auracast.security.EncryptedPayload
import com.example.auracast.security.SecretCipher
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "paired_devices")
data class PairedDeviceEntity(
    @PrimaryKey val deviceId: String,
    val deviceName: String,
    val lastHost: String,
    val port: Int,
    val preferredTransport: String,
    val encryptedSecretBase64: String,
    val secretIvBase64: String,
    val certFingerprintSha256: String?,
    val pairedAtMs: Long,
    val lastConnectedAtMs: Long,
    val autoReconnect: Boolean = true
)

@Entity(tableName = "connection_history")
data class ConnectionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceId: String,
    val deviceName: String,
    val transportMode: String,
    val startedAtMs: Long,
    val endedAtMs: Long?,
    val peakResolution: String,
    val averageFps: Int,
    val statusNote: String
)

data class PairedDevice(
    val deviceId: String,
    val deviceName: String,
    val lastHost: String,
    val port: Int,
    val preferredTransport: TransportMode,
    val certFingerprintSha256: String?,
    val pairedAtMs: Long,
    val lastConnectedAtMs: Long,
    val autoReconnect: Boolean
)

@Dao
interface PairedDeviceDao {
    @Query("SELECT * FROM paired_devices ORDER BY lastConnectedAtMs DESC")
    fun observeAll(): Flow<List<PairedDeviceEntity>>

    @Query("SELECT * FROM paired_devices WHERE deviceId = :deviceId LIMIT 1")
    suspend fun getById(deviceId: String): PairedDeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PairedDeviceEntity)

    @Query("DELETE FROM paired_devices WHERE deviceId = :deviceId")
    suspend fun deleteById(deviceId: String)

    @Query("DELETE FROM paired_devices")
    suspend fun deleteAll()
}

@Dao
interface ConnectionHistoryDao {
    @Query("SELECT * FROM connection_history ORDER BY startedAtMs DESC LIMIT 30")
    fun observeRecent(): Flow<List<ConnectionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ConnectionHistoryEntity): Long

    @Query("UPDATE connection_history SET endedAtMs = :endedAtMs, averageFps = :avgFps, statusNote = :note WHERE id = :id")
    suspend fun completeSession(id: Long, endedAtMs: Long, avgFps: Int, note: String)

    @Query("DELETE FROM connection_history")
    suspend fun clearAll()
}

@Database(
    entities = [PairedDeviceEntity::class, ConnectionHistoryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AuraCastDatabase : RoomDatabase() {
    abstract fun pairedDeviceDao(): PairedDeviceDao
    abstract fun connectionHistoryDao(): ConnectionHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AuraCastDatabase? = null

        fun getInstance(context: Context): AuraCastDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AuraCastDatabase::class.java,
                    "auracast_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

class DeviceRepository(
    private val pairedDeviceDao: PairedDeviceDao,
    private val historyDao: ConnectionHistoryDao,
    private val cipher: SecretCipher
) {
    val pairedDevices: Flow<List<PairedDevice>> =
        kotlinx.coroutines.flow.flow {
            pairedDeviceDao.observeAll().collect { list ->
                emit(list.map { it.toDomain() })
            }
        }

    val recentHistory: Flow<List<ConnectionHistoryEntity>> = historyDao.observeRecent()

    suspend fun savePairedDevice(
        deviceId: String,
        deviceName: String,
        host: String,
        port: Int,
        transport: TransportMode,
        rawSecretBase64: String,
        certFingerprintSha256: String? = null
    ) {
        val now = System.currentTimeMillis()
        val encrypted = cipher.encrypt(rawSecretBase64)
        pairedDeviceDao.upsert(
            PairedDeviceEntity(
                deviceId = deviceId,
                deviceName = deviceName,
                lastHost = host,
                port = port,
                preferredTransport = transport.name,
                encryptedSecretBase64 = encrypted.ciphertextBase64,
                secretIvBase64 = encrypted.ivBase64,
                certFingerprintSha256 = certFingerprintSha256,
                pairedAtMs = now,
                lastConnectedAtMs = now,
                autoReconnect = true
            )
        )
    }

    suspend fun decryptSecret(deviceId: String): String? {
        val entity = pairedDeviceDao.getById(deviceId) ?: return null
        return runCatching {
            cipher.decrypt(
                EncryptedPayload(
                    ciphertextBase64 = entity.encryptedSecretBase64,
                    ivBase64 = entity.secretIvBase64
                )
            )
        }.getOrNull()
    }

    suspend fun getPairedDevice(deviceId: String): PairedDevice? =
        pairedDeviceDao.getById(deviceId)?.toDomain()

    suspend fun markConnected(deviceId: String, host: String, transport: TransportMode) {
        val existing = pairedDeviceDao.getById(deviceId) ?: return
        pairedDeviceDao.upsert(
            existing.copy(
                lastHost = host,
                preferredTransport = transport.name,
                lastConnectedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun forgetDevice(deviceId: String) {
        pairedDeviceDao.deleteById(deviceId)
    }

    suspend fun startHistoryEntry(
        deviceId: String,
        deviceName: String,
        transport: TransportMode,
        resolutionLabel: String
    ): Long {
        return historyDao.insert(
            ConnectionHistoryEntity(
                deviceId = deviceId,
                deviceName = deviceName,
                transportMode = transport.name,
                startedAtMs = System.currentTimeMillis(),
                endedAtMs = null,
                peakResolution = resolutionLabel,
                averageFps = 0,
                statusNote = "Active"
            )
        )
    }

    suspend fun finishHistoryEntry(id: Long, avgFps: Int, note: String) {
        historyDao.completeSession(id, System.currentTimeMillis(), avgFps, note)
    }

    suspend fun resetAllData() {
        pairedDeviceDao.deleteAll()
        historyDao.clearAll()
    }

    private fun PairedDeviceEntity.toDomain(): PairedDevice = PairedDevice(
        deviceId = deviceId,
        deviceName = deviceName,
        lastHost = lastHost,
        port = port,
        preferredTransport = runCatching { TransportMode.valueOf(preferredTransport) }
            .getOrDefault(TransportMode.WIFI),
        certFingerprintSha256 = certFingerprintSha256,
        pairedAtMs = pairedAtMs,
        lastConnectedAtMs = lastConnectedAtMs,
        autoReconnect = autoReconnect
    )
}
