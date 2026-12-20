package app.kotoba

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.*
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Entity(indices=[Index("folderId")],foreignKeys=[ForeignKey(entity=Folder::class,
    parentColumns=["id"],childColumns=["folderId"],onDelete=ForeignKey.RESTRICT)])
data class Note(
    @PrimaryKey val id: String,
    val title: String,
    val created: Long,
    val owner: String,
    val duration: Long = 0,
    val stage: String = "recording",
    val progress: Long = 0,
    val info: String = "",
    val warning: String = "",
    val firstJa: Long = -1,
    val firstZh: Long = -1,
    val checks: Int = 0,
    val changes: Int = 0,
    val reviewMs: Long = 0,
    val uploaded: Long = 0,
    val dollars: Double = 0.0,
    val folderId:Long?=null,
    @ColumnInfo(defaultValue="0") val needsLocation:Boolean=false,
    @ColumnInfo(defaultValue="'ja>zh'") val languages:SpeechLanguages=SpeechLanguages()
)

@Entity(indices=[Index("note","polished","start")])
data class Caption(
    val note: String, val start: Long, val end: Long, val ja: String, val zh: String = "",
    val polished: Boolean = false, val checked: Boolean = false,
    val oldJa: String = "", val oldZh: String = "", val changed: Long = 0,
    @PrimaryKey(autoGenerate=true) val uid: Long = 0
) { fun slice() = Slice(start,end,ja) }

@Entity(indices=[Index("note")])
data class Gap(val note:String, val start:Long, val end:Long, @PrimaryKey(autoGenerate=true) val uid:Long=0)

@Dao interface Store {
    @Query("SELECT * FROM RecordingSummary WHERE noteId=:id")
    fun summary(id:String):Flow<RecordingSummary?>
    @Insert(onConflict=OnConflictStrategy.REPLACE)
    suspend fun saveSummary(item:RecordingSummary)
    @Query("DELETE FROM RecordingSummary WHERE noteId=:id")
    suspend fun deleteSummary(id:String)
    @Query("SELECT * FROM Note ORDER BY created DESC") fun notes(): Flow<List<Note>>
    @Query("SELECT * FROM Note WHERE id=:id") suspend fun get(id:String): Note?
    @Query("SELECT * FROM Note WHERE stage='recording'") suspend fun interrupted(): List<Note>
    @Query("SELECT * FROM Note WHERE stage!='recording' AND stage!='done' AND owner=:owner") suspend fun unfinished(owner:String): List<Note>
    @Insert suspend fun add(item: Note)
    @Query("UPDATE Note SET duration=:ms WHERE id=:id") suspend fun length(id:String,ms:Long)
    @Query("UPDATE Note SET duration=:ms,stage='waiting',info='',needsLocation=1 WHERE id=:id AND stage='recording' AND :ms>0")
    suspend fun finishRecording(id:String,ms:Long):Int
    @Query("UPDATE Note SET stage=:state, info=:info WHERE id=:id") suspend fun stage(id:String,state:String,info:String="")
    @Query("UPDATE Note SET warning=:msg WHERE id=:id") suspend fun warn(id:String,msg:String)
    @Query("UPDATE Note SET title=:title WHERE id=:id") suspend fun rename(id:String,title:String)
    @Query("SELECT * FROM Folder ORDER BY name COLLATE NOCASE, id") fun folders():Flow<List<Folder>>
    @Query("SELECT * FROM Folder") suspend fun folderList():List<Folder>
    @Insert suspend fun addFolder(folder:Folder):Long
    @Update suspend fun updateFolder(folder:Folder)
    @Delete suspend fun deleteFolder(folder:Folder)
    @Query("UPDATE Folder SET parentId=:parent WHERE parentId=:id") suspend fun liftFolders(id:Long,parent:Long?)
    @Query("UPDATE Note SET folderId=:parent WHERE folderId=:id") suspend fun liftNotes(id:Long,parent:Long?)
    @Query("UPDATE Note SET folderId=:folder,needsLocation=0 WHERE id=:id AND stage!='recording'")
    suspend fun place(id:String,folder:Long?):Int
    @Query("UPDATE Note SET progress=:ms WHERE id=:id") suspend fun progress(id:String,ms:Long)
    @Query("UPDATE Note SET firstJa=:ms WHERE id=:id AND firstJa<0") suspend fun firstJa(id:String,ms:Long)
    @Query("UPDATE Note SET firstZh=:ms WHERE id=:id AND firstZh<0") suspend fun firstZh(id:String,ms:Long)
    @Query("UPDATE Note SET checks=checks+1, changes=changes+:n, reviewMs=:ms WHERE id=:id") suspend fun review(id:String,ms:Long,n:Int)
    @Query("UPDATE Note SET dollars=dollars+:usd, uploaded=uploaded+:bytes WHERE id=:id") suspend fun usage(id:String,usd:Double,bytes:Long)
    @Query("SELECT * FROM Caption WHERE note=:id AND polished=:final ORDER BY start,uid") fun watch(id:String,final:Boolean): Flow<List<Caption>>
    @Query("SELECT * FROM Caption WHERE note=:id AND polished=:final AND start<:b AND end>:a ORDER BY start,uid") suspend fun range(id:String,final:Boolean,a:Long,b:Long): List<Caption>
    @Query("SELECT * FROM Caption WHERE note=:id AND polished=:final AND zh='' ORDER BY start LIMIT 10") suspend fun missing(id:String,final:Boolean): List<Caption>
    @Query("SELECT * FROM Caption WHERE note=:id AND polished=1 ORDER BY start DESC LIMIT 5") suspend fun previous(id:String):List<Caption>
    @Insert suspend fun put(c:Caption):Long
    @Delete suspend fun erase(c:List<Caption>)
    @Query("UPDATE Caption SET zh=:text WHERE uid=:uid AND zh=''") suspend fun translate(uid:Long,text:String):Int
    @Query("UPDATE Caption SET checked=1 WHERE note=:id AND polished=0 AND uid IN (:ids)") suspend fun checked(id:String,ids:List<Long>)
    @Insert suspend fun addGap(gap:Gap)
    @Delete suspend fun removeGap(gap:Gap)
    @Query("SELECT * FROM Gap WHERE note=:id ORDER BY start LIMIT 1") suspend fun gap(id:String):Gap?
    @Query("SELECT COUNT(*) FROM Gap WHERE note=:id") fun gaps(id:String): Flow<Int>
    @Query("DELETE FROM Caption WHERE note=:id") suspend fun deleteText(id:String)
    @Query("DELETE FROM Gap WHERE note=:id") suspend fun deleteGaps(id:String)
    @Query("DELETE FROM Note WHERE id=:id") suspend fun deleteNote(id:String)
}

@TypeConverters(LanguageConverter::class)
@Database(entities=[Note::class,Caption::class,Gap::class,Folder::class,RecordingSummary::class],version=4)
abstract class LocalDb : RoomDatabase() { abstract fun dao():Store }

fun ownerFor(key:String,space:String):String {
    val token=MessageDigest.getInstance("SHA-256").digest((space+"\n"+key).toByteArray())
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(token)
}

class Credentials(val key:String,val space:String,val owner:String) {
    val host = validHost(space)
    init { require(key.length in 8..512 && key.all { it.code in 33..126 }) { "请检查 API Key" } }
}
class Vault(context:Context) {
    private val prefs = context.getSharedPreferences("vault",Context.MODE_PRIVATE)
    private val alias = "kotoba-key-v1"
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun aes():SecretKey = store().getKey(alias,null) as? SecretKey ?:
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    @Synchronized fun save(c:Credentials) {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,aes())
        val bytes=cipher.iv+cipher.doFinal(c.key.toByteArray())
        check(prefs.edit().putString("value",Base64.encodeToString(bytes,Base64.NO_WRAP))
            .putString("space",c.space).putString("owner",c.owner).commit())
    }
    @Synchronized fun load():Credentials? = runCatching {
        val bytes=Base64.decode(prefs.getString("value",null) ?: return null,Base64.NO_WRAP)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,aes(),GCMParameterSpec(128,bytes,0,12))
        Credentials(String(cipher.doFinal(bytes,12,bytes.size-12)),prefs.getString("space","")!!,prefs.getString("owner","")!!)
    }.getOrNull()
    @Synchronized fun clear() {
        check(prefs.edit().clear().commit())
        store().deleteEntry(alias)
    }
}

data class Live(val id:String="",val time:Long=0,val status:String="正在连接",val partial:Slice?=null,
    val zh:String="",val volume:Float=0f,val reviewing:Boolean=false,val stopping:Boolean=false,
    val turn:Long=0, val translatedSource:String?=null,
    val recent:List<Caption> = emptyList(), val revision:DraftRevision?=null,
    val languages:SpeechLanguages=SpeechLanguages())

class App:Application() {
    val db by lazy { Room.databaseBuilder(this,LocalDb::class.java,"kotoba.db").addMigrations(FOLDER_MIGRATION,SUMMARY_MIGRATION,LANGUAGE_MIGRATION).build() }
    val dao get()=db.dao()
    val library by lazy { Library(db) }
    internal val summaries by lazy { SummaryService(this) }
    val vault by lazy { Vault(this) }
    val io = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    val current = MutableStateFlow(Live())
    val error = MutableStateFlow("")
    val credentials = MutableStateFlow<Credentials?>(null)
    val ready = MutableStateFlow(false)
    fun sound(id:String) = File(noBackupFilesDir,"$id.wav")
    override fun onCreate() {
        super.onCreate()
        io.launch {
            credentials.value = vault.load()
            for (note in dao.interrupted()) {
                val f=sound(note.id)
                val ms=runCatching {repair(f)}.getOrDefault(0L)
                dao.warn(note.id,"上次录音意外中止，仅恢复已写入的音频")
                if(ms>0) {
                    db.withTransaction {
                        dao.addGap(Gap(note.id,0,ms))
                        dao.finishRecording(note.id,ms)
                    }
                } else {
                    dao.length(note.id,0)
                    dao.stage(note.id,"empty","未能恢复音频")
                }
            }
            credentials.value?.let { c -> dao.unfinished(c.owner).filter { it.stage!="failed" && it.duration>0 }.forEach { enqueue(it.id) } }
            ready.value=true
        }
    }
    fun enqueue(id:String,replace:Boolean=false) {
        val job=OneTimeWorkRequestBuilder<PolishWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf("id" to id)).addTag("polish")
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,15,TimeUnit.SECONDS).build()
        WorkManager.getInstance(this).enqueueUniqueWork(id,if(replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,job)
    }
    suspend fun switch(c:Credentials?) = withContext(Dispatchers.IO) {
        check(current.value.id.isEmpty())
        WorkManager.getInstance(this@App).cancelAllWorkByTag("polish").result.get()
        summaries.clearAll()
        Network.cancel()
        if(c==null) vault.clear() else vault.save(c)
        credentials.value=c
        if(c!=null) dao.unfinished(c.owner).filter { it.duration>0 }.forEach{enqueue(it.id)}
    }
    suspend fun remove(id:String) = withContext(Dispatchers.IO+NonCancellable) {
        check(current.value.id!=id)
        summaries.clear(id)
        WorkManager.getInstance(this@App).cancelUniqueWork(id).result.get()
        db.withTransaction {
            if(dao.get(id)==null) return@withTransaction
            dao.deleteGaps(id)
            dao.deleteText(id)
            dao.deleteNote(id)
            val audio=sound(id)
            if(audio.exists() && !audio.delete()) throw LibraryProblem(R.string.cannot_delete_sound)
        }
    }
}
