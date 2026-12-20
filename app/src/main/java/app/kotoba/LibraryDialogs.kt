package app.kotoba

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable private fun ActionRow(icon:ImageVector,label:String,danger:Boolean=false,onClick:()->Unit) {
    val color=if(danger) MaterialTheme.colorScheme.error else Brown
    Row(Modifier.fillMaxWidth().clip(actionShape).clickable(onClick=onClick)
        .padding(horizontal=12.dp,vertical=15.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,Modifier.size(21.dp),tint=color)
        Spacer(Modifier.width(18.dp))
        Text(label,color=color,fontSize=17.sp)
    }
}

@Composable internal fun LibraryDialog(
    app:App,folders:List<Folder>,initial:LibraryAction,note:Note?=null,folder:Folder?=null,
    parent:Long?=null,close:(String?)->Unit
) {
    val s=LocalStrings.current
    val saving=initial==LibraryAction.Save
    val itemName=note?.title ?: folder?.name.orEmpty()
    val original=note?.folderId ?: folder?.parentId
    var screen by rememberSaveable { mutableStateOf(initial) }
    var destination by rememberSaveable {
        mutableStateOf(if(saving) null else if(initial==LibraryAction.New) parent else original)
    }
    var name by rememberSaveable { mutableStateOf(if(initial==LibraryAction.New) "" else itemName) }
    var message by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val choosing=screen==LibraryAction.Move || screen==LibraryAction.Save
    val creatingInside=screen==LibraryAction.New && initial!=LibraryAction.New
    val naming=screen==LibraryAction.New || screen==LibraryAction.Rename
    val validation=if(naming) nameIssue(name,screen==LibraryAction.New || folder!=null) else null
    val children=remember(folders,destination,folder?.id) {
        folders.filter { it.parentId==destination && it.id!=folder?.id }
    }
    fun navigate(to:Long?) { destination=to;message="" }
    fun show(action:LibraryAction) {
        message=""
        screen=action
        if(action==LibraryAction.New) name=""
    }
    fun runAction(block:suspend ()->Unit) {
        if(busy) return
        busy=true
        message=""
        scope.launch {
            try { block() }
            catch(e:CancellationException) { throw e }
            catch(e:LibraryProblem) { message=s(e.reason) }
            catch(_:Exception) { message=s(R.string.operation_error) }
            finally { busy=false }
        }
    }
    fun dismiss() {
        if(busy) return
        when {
            creatingInside -> show(if(saving) LibraryAction.Save else LibraryAction.Move)
            saving -> runAction { app.library.moveNote(requireNotNull(note).id,null);close(null) }
            else -> close(null)
        }
    }
    fun confirm()=runAction {
        when(screen) {
            LibraryAction.New -> {
                val id=app.library.create(name,destination)
                if(creatingInside) {
                    navigate(id)
                    show(if(saving) LibraryAction.Save else LibraryAction.Move)
                } else close(s(R.string.folder_created))
            }
            LibraryAction.Rename -> {
                if(note!=null) app.library.renameNote(note.id,name)
                else app.library.renameFolder(requireNotNull(folder).id,name)
                close(s(R.string.renamed))
            }
            LibraryAction.Delete -> {
                if(note!=null) app.remove(note.id) else app.library.removeFolder(requireNotNull(folder).id)
                close(if(note!=null) s(R.string.record_deleted) else s(R.string.folder_deleted))
            }
            LibraryAction.Move,LibraryAction.Save -> {
                if(note!=null) app.library.moveNote(note.id,destination)
                else app.library.moveFolder(requireNotNull(folder).id,destination)
                val place=folders.find { it.id==destination }?.name ?: s(R.string.root)
                close(s(if(saving) R.string.saved_to else R.string.moved_to,place))
            }
            LibraryAction.Menu -> Unit
        }
    }
    val heading=when(screen) {
        LibraryAction.Menu -> itemName
        LibraryAction.New -> s(R.string.new_folder)
        LibraryAction.Rename -> if(note!=null) s(R.string.rename_record) else s(R.string.rename_folder)
        LibraryAction.Delete -> if(note!=null) s(R.string.delete_record_question) else s(R.string.delete_folder_question)
        LibraryAction.Move -> if(note!=null) s(R.string.move_record) else s(R.string.move_folder)
        LibraryAction.Save -> s(R.string.save_location)
    }
    AlertDialog(onDismissRequest=::dismiss,containerColor=Paper,title={
        Text(heading,fontFamily=Mincho,fontSize=23.sp,fontWeight=FontWeight.SemiBold,
            maxLines=2,overflow=TextOverflow.Ellipsis)
    },text={
        Column(Modifier.fillMaxWidth()) {
            if(choosing) {
                Text(itemName,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(saving) Text(s(R.string.save_location_hint),
                    modifier=Modifier.padding(top=6.dp),color=Muted,fontSize=13.sp)
                LocationTrail(folders,destination,::navigate)
                HorizontalDivider(color=Rule)
                key(destination) {
                    Column(Modifier.weight(1f,fill=false).heightIn(max=264.dp)
                        .verticalScroll(rememberScrollState())) {
                        for(child in children) {
                            Row(Modifier.fillMaxWidth().clip(actionShape)
                                .clickable(enabled=!busy) { navigate(child.id) }.padding(horizontal=8.dp,vertical=12.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                FolderMark()
                                Text(child.name,Modifier.weight(1f).padding(horizontal=14.dp),
                                    color=Brown,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=16.sp)
                                Text("›",color=Muted,fontSize=20.sp)
                            }
                        }
                        if(children.isEmpty()) Text(s(R.string.no_subfolders),color=Muted,fontSize=14.sp,
                            modifier=Modifier.padding(vertical=18.dp,horizontal=8.dp))
                    }
                }
                TextButton(enabled=!busy,onClick={ show(LibraryAction.New) }) {
                    Icon(Icons.Default.Add,null,Modifier.size(18.dp))
                    Text(s(R.string.new_folder))
                }
            } else Column(Modifier.verticalScroll(rememberScrollState())) {
                when {
                    screen==LibraryAction.Menu -> {
                        Text(folders.pathLabel(original,s(R.string.root)),fontSize=13.sp,color=Muted,maxLines=2,
                            overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(bottom=12.dp))
                        HorizontalDivider(color=Rule)
                        ActionRow(Icons.Default.Edit,s(R.string.rename)) { show(LibraryAction.Rename) }
                        ActionRow(Icons.AutoMirrored.Filled.ArrowForward,s(R.string.move)) { show(LibraryAction.Move) }
                        ActionRow(Icons.Default.Delete,s(R.string.delete),true) { show(LibraryAction.Delete) }
                    }
                    naming -> {
                        if(screen==LibraryAction.New) Text(folders.pathLabel(destination,s(R.string.root)),color=Muted,
                            modifier=Modifier.padding(bottom=10.dp),maxLines=2,overflow=TextOverflow.Ellipsis)
                        OutlinedTextField(value=name,onValueChange={ name=it;message="" },
                            label={ Text(if(screen==LibraryAction.New || folder!=null) s(R.string.folder_name) else s(R.string.record_name)) },
                            enabled=!busy,singleLine=true,modifier=Modifier.fillMaxWidth(),
                            isError=message.isNotBlank() || name.isNotEmpty() && validation!=null)
                        if(name.isNotEmpty() && validation!=null)
                            Text(s(validation),color=MaterialTheme.colorScheme.error,fontSize=13.sp)
                    }
                    screen==LibraryAction.Delete -> {
                        Text(s(R.string.quoted_name,itemName),color=Brown,fontWeight=FontWeight.Medium,maxLines=3,overflow=TextOverflow.Ellipsis)
                        Text(if(note!=null) s(R.string.delete_record_hint)
                            else s(R.string.delete_folder_hint),
                            modifier=Modifier.padding(top=12.dp),color=Muted)
                    }
                }
            }
            if(message.isNotEmpty()) Text(message,color=MaterialTheme.colorScheme.error,fontSize=14.sp)
        }
    },confirmButton={
        if(screen!=LibraryAction.Menu) {
            val remove=screen==LibraryAction.Delete
            Button(onClick=::confirm,enabled=!busy && validation==null &&
                (screen!=LibraryAction.Move || destination!=original),shape=actionShape,
                colors=ButtonDefaults.buttonColors(containerColor=if(remove) MaterialTheme.colorScheme.error else Sepia)) {
                Text(when(screen) {
                    LibraryAction.New -> s(R.string.create)
                    LibraryAction.Move -> s(R.string.move_here)
                    LibraryAction.Save -> s(R.string.save_here)
                    LibraryAction.Delete -> s(R.string.confirm_delete)
                    else -> s(R.string.save)
                })
            }
        }
    },dismissButton={
        if(screen!=LibraryAction.Save || destination!=null) {
            TextButton(enabled=!busy,onClick=::dismiss) {
                Text(if(screen==LibraryAction.Save) s(R.string.keep_root) else s(R.string.cancel))
            }
        }
    })
}
