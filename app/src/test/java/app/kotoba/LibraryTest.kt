package app.kotoba

import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class LibraryTest {
    private fun scenario(block:suspend (App)->Unit)=runBlocking {
        withContext(Dispatchers.IO) {
            val app=RuntimeEnvironment.getApplication() as App
            withTimeout(15000) { while(!app.ready.value) delay(15) }
            block(app)
        }
    }

    @Test fun migratesVersionOneWithBothTranscriptsAndGaps()=checkUpgrade(1)
    @Test fun migratesVersionTwoWithFolderAndBothTranscripts()=checkUpgrade(2)
    @Test fun migratesVersionThreeWithOriginalDirection()=checkUpgrade(3)

    private fun checkUpgrade(version:Int)=scenario { app ->
        val dbName="legacy$version.db"
        val schema=JSONObject(File("schemas/app.kotoba.LocalDb/$version.json").readText()).getJSONObject("database")
        app.openOrCreateDatabase(dbName,0,null).use { old ->
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i)
                fun create(part:JSONObject) {
                    old.execSQL(part.getString("createSql").replace("${'$'}{TABLE_NAME}",entity.getString("tableName")))
                }
                create(entity)
                val indices=entity.optJSONArray("indices")
                if(indices!=null) for(j in 0 until indices.length()) create(indices.getJSONObject(j))
            }
            if(version>=2) old.execSQL("INSERT INTO Folder(name,parentId,id) VALUES('保留',NULL,42)")
            val extra=if(version>=2) ",42,0" else ""
            old.execSQL("INSERT INTO Note VALUES('old','日语讲座',1,'local',2000,'done',2000,'','',1,2,3,4,5,6,0.0$extra)")
            old.execSQL("INSERT INTO Caption VALUES('old',0,1000,'紙','纸',0,0,'','',0,1)")
            old.execSQL("INSERT INTO Caption VALUES('old',0,1000,'神','神',1,0,'','',0,2)")
            old.execSQL("INSERT INTO Gap VALUES('old',1000,2000,1)")
            old.version=version
        }
        val db=Room.databaseBuilder(app,LocalDb::class.java,dbName).addMigrations(FOLDER_MIGRATION,SUMMARY_MIGRATION,LANGUAGE_MIGRATION).build()
        try {
            val dao=db.dao()
            val old=dao.get("old")!!
            assertEquals("ja>zh",old.languages.encode())
            val pair=SpeechLanguages.decode("ja,en>ko")
            dao.add(old.copy(id="pair",languages=pair))
            assertEquals(pair,dao.get("pair")!!.languages)
            assertEquals("日语讲座",old.title)
            if(version==1) assertNull(old.folderId) else {
                assertEquals(42L,old.folderId)
                assertEquals("保留",dao.folderList().single().name)
            }
            dao.saveSummary(RecordingSummary(old.id,true,"zh-CN","digest",SUMMARY_MODEL,"summary"))
            assertEquals("summary",dao.summary(old.id).first()?.content)
            assertFalse(old.needsLocation)
            assertEquals(3,old.checks)
            val library=Library(db)
            val folder=library.create("日本語",null)
            library.moveNote("old",folder)
            assertEquals(old.copy(folderId=folder),dao.get("old"))
            assertEquals("纸",dao.range("old",false,0,2000).single().zh)
            assertEquals("神",dao.range("old",true,0,2000).single().ja)
            assertEquals(1000L,dao.gap("old")!!.start)
        } finally { db.close();app.deleteDatabase(dbName) }
    }

    @Test fun stopsPromptOnceAndMovementDoesNotChangePolishOrAudio()=scenario { app ->
        val id="location"
        val l=app.library
        app.dao.add(Note(id,"一",1,"user"))
        app.sound(id).writeBytes(byteArrayOf(7,8,9))
        assertEquals(0,app.dao.finishRecording(id,0))
        assertFalse(app.dao.get(id)!!.needsLocation)
        assertEquals(1,app.dao.finishRecording(id,1500))
        app.dao.stage(id,"polishing")
        val folder=l.create("  例会  ",null)
        assertTrue(app.dao.get(id)!!.needsLocation)
        l.moveNote(id,folder)
        app.dao.progress(id,1500)
        app.dao.stage(id,"done")
        assertEquals(0,app.dao.finishRecording(id,1500))
        assertEquals("done",app.dao.get(id)!!.stage)
        assertFalse(app.dao.get(id)!!.needsLocation)
        assertEquals(folder,app.dao.get(id)!!.folderId)
        l.renameNote(id,"  新标题  ")
        l.moveNote(id,null)
        assertNull(app.dao.get(id)!!.folderId)
        assertEquals("新标题",app.dao.get(id)!!.title)
        assertEquals(1500L,app.dao.get(id)!!.progress)
        assertArrayEquals(byteArrayOf(7,8,9),app.sound(id).readBytes())
        app.sound(id).delete()
        Unit
    }

    @Test fun movesTreeRejectsCyclesAndPromotesContentsWhenDeleting()=scenario { app ->
        val l=app.library
        val a=l.create("课程",null)
        val b=l.create("艺术",a)
        val c=l.create("版画",b)
        val d=l.create("归档",null)
        val note=Note("clip","节选",1,"local",4000,"done",folderId=b)
        app.dao.add(note)
        assertTrue(runCatching { l.moveFolder(a,c) }.exceptionOrNull() is LibraryProblem)
        assertTrue(runCatching { l.moveFolder(b,b) }.exceptionOrNull() is LibraryProblem)
        assertTrue(runCatching { l.create(" 艺术 ",a) }.exceptionOrNull() is LibraryProblem)
        assertTrue(runCatching { l.create(" ",a) }.exceptionOrNull() is LibraryProblem)
        l.renameFolder(b,"美术")
        l.moveFolder(b,d)
        assertEquals("根目录 / 归档 / 美术 / 版画",app.dao.folderList().pathLabel(c))
        val x=l.create("版画",d)
        assertTrue(runCatching { l.removeFolder(b) }.exceptionOrNull() is LibraryProblem)
        assertEquals(b,app.dao.get(note.id)!!.folderId)
        l.renameFolder(x,"其他")
        l.removeFolder(b)
        assertEquals(note.copy(folderId=d),app.dao.get(note.id))
        assertEquals("根目录 / 归档 / 版画",app.dao.folderList().pathLabel(c))
        assertTrue(runCatching { l.moveNote(note.id,b) }.exceptionOrNull() is LibraryProblem)
        l.removeFolder(d)
        assertNull(app.dao.get(note.id)!!.folderId)
        assertEquals("根目录 / 版画",app.dao.folderList().pathLabel(c))
    }
}
