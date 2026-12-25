package com.pendentai.data.local

import android.content.Context
import android.util.Base64
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.security.SecureRandom

@Database(
    entities = [
        ReminderEntity::class,
        TaskEntity::class,
        NoteEntity::class,
        CalendarLinkEntity::class,
        ActionRequestEntity::class,
        AuditLogEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class PendentDatabase : RoomDatabase() {
    abstract fun reminders(): ReminderDao
    abstract fun tasks(): TaskDao
    abstract fun notes(): NoteDao
    abstract fun calendar(): CalendarDao
    abstract fun actions(): ActionDao
    abstract fun audit(): AuditDao

    companion object {
        @Volatile
        private var instance: PendentDatabase? = null

        fun get(context: Context): PendentDatabase =
            instance ?: synchronized(this) {
                instance ?: buildEncrypted(context.applicationContext).also { instance = it }
            }

        private fun buildEncrypted(context: Context): PendentDatabase {
            System.loadLibrary("sqlcipher")
            val keyBytes = getOrCreateDatabaseKey(context)
            val factory = SupportOpenHelperFactory(keyBytes)
            return Room.databaseBuilder(
                context,
                PendentDatabase::class.java,
                "pendentai_encrypted.db",
            )
                .openHelperFactory(factory)
                .fallbackToDestructiveMigration()
                .build()
        }

        private fun getOrCreateDatabaseKey(context: Context): ByteArray {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val prefs = EncryptedSharedPreferences.create(
                context,
                "pendentai_keystore_meta",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            val existing = prefs.getString("db_passphrase_b64", null)
            if (existing != null) return Base64.decode(existing, Base64.NO_WRAP)

            val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
            prefs.edit()
                .putString("db_passphrase_b64", Base64.encodeToString(fresh, Base64.NO_WRAP))
                .apply()
            return fresh
        }
    }
}
