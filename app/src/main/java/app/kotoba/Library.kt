package app.kotoba

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase

// Null means the root. Audio, captions and WorkManager always use the original
// recording ID, independent of its display name and position in the library.
@Entity(indices=[Index("parentId")],foreignKeys=[ForeignKey(entity=Folder::class,
    parentColumns=["id"],childColumns=["parentId"],onDelete=ForeignKey.RESTRICT)])
data class Folder(val name:String,val parentId:Long?=null,@PrimaryKey(autoGenerate=true) val id:Long=0)

val FOLDER_MIGRATION=object:Migration(1,2) {
    override fun migrate(db:SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE Folder (name TEXT NOT NULL, parentId INTEGER,
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            FOREIGN KEY(parentId) REFERENCES Folder(id) ON UPDATE NO ACTION ON DELETE RESTRICT)""")
        db.execSQL("CREATE INDEX index_Folder_parentId ON Folder(parentId)")
        db.execSQL("ALTER TABLE Note ADD COLUMN folderId INTEGER REFERENCES Folder(id) ON UPDATE NO ACTION ON DELETE RESTRICT")
        db.execSQL("ALTER TABLE Note ADD COLUMN needsLocation INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE INDEX index_Note_folderId ON Note(folderId)")
    }
}

internal class LibraryProblem(@androidx.annotation.StringRes val reason:Int):Exception()

internal fun List<Folder>.pathTo(id:Long?):List<Folder> {
    if(id==null) return emptyList()
    val index=associateBy { it.id }
    val path=mutableListOf<Folder>()
    val visited=mutableSetOf<Long>()
    var next=id
    while(next!=null && visited.add(next)) {
        val folder=index[next] ?: break
        path.add(folder)
        next=folder.parentId
    }
    return path.asReversed()
}

internal fun List<Folder>.pathLabel(id:Long?,root:String="根目录")=
    (listOf(root)+pathTo(id).map { it.name }).joinToString(" / ")

internal fun nameIssue(value:String,folder:Boolean):Int? {
    val name=value.trim()
    return when {
        name.isEmpty() -> R.string.name_empty
        name.length>60 -> R.string.name_long
        name.any { it.isISOControl() } -> R.string.name_control
        folder && (name=="." || name==".." || '/' in name || '\\' in name) -> R.string.name_path
        else -> null
    }
}

class Library(private val db:LocalDb) {
    private val dao get()=db.dao()

    private fun List<Folder>.required(id:Long)=find { it.id==id }
        ?: throw LibraryProblem(R.string.folder_gone)

    // Validate against the current tree inside the write transaction. UI lists
    // can be stale, especially when the destination dialog survived rotation.
    private fun List<Folder>.checkDestination(folder:Folder) {
        nameIssue(folder.name,true)?.let { throw LibraryProblem(it) }
        folder.parentId?.let { parent ->
            required(parent)
            if(pathTo(parent).any { it.id==folder.id }) throw LibraryProblem(R.string.folder_loop)
        }
        if(any { it.parentId==folder.parentId && it.id!=folder.id && it.name.equals(folder.name,true) })
            throw LibraryProblem(R.string.folder_exists)
    }

    suspend fun create(name:String,parent:Long?):Long=db.withTransaction {
        val folder=Folder(name.trim(),parent)
        dao.folderList().checkDestination(folder)
        dao.addFolder(folder)
    }

    private suspend fun change(id:Long,edit:(Folder)->Folder)=db.withTransaction {
        val all=dao.folderList()
        val updated=edit(all.required(id))
        all.checkDestination(updated)
        dao.updateFolder(updated)
    }
    suspend fun renameFolder(id:Long,name:String)=change(id) { it.copy(name=name.trim()) }
    suspend fun moveFolder(id:Long,to:Long?)=change(id) { it.copy(parentId=to) }

    suspend fun removeFolder(id:Long)=db.withTransaction {
        val all=dao.folderList()
        val folder=all.required(id)
        val siblings=all.filter { it.parentId==folder.parentId && it.id!=id }
        if(all.any { child -> child.parentId==id && siblings.any { it.name.equals(child.name,true) } })
            throw LibraryProblem(R.string.child_conflict)
        dao.liftNotes(id,folder.parentId)
        dao.liftFolders(id,folder.parentId)
        dao.deleteFolder(folder)
    }

    suspend fun moveNote(id:String,to:Long?)=db.withTransaction {
        if(to!=null) dao.folderList().required(to)
        if(dao.place(id,to)!=1) throw LibraryProblem(R.string.cannot_move)
    }

    suspend fun renameNote(id:String,name:String) {
        nameIssue(name,false)?.let { throw LibraryProblem(it) }
        dao.rename(id,name.trim())
    }
}
