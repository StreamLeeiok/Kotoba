package app.kotoba

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class LibraryAction { Menu, New, Rename, Delete, Move, Save }

@Composable internal fun FolderMark(modifier:Modifier=Modifier) {
    Canvas(modifier.size(30.dp)) {
        val w=size.width
        val h=size.height
        val r=CornerRadius(w*.085f)
        drawRoundRect(Sepia, Offset(0f,h*.14f),Size(w*.47f,h*.31f),r)
        drawRoundRect(Sepia, Offset(0f,h*.26f),Size(w,h*.60f),r)
        drawRoundRect(Color(0xFFD6985C), Offset(0f,h*.36f),Size(w,h*.51f),r)
    }
}

@Composable internal fun LocationTrail(folders:List<Folder>,current:Long?,open:(Long?)->Unit) {
    val s=LocalStrings.current
    val path=remember(folders,current) { folders.pathTo(current) }
    val scroll=rememberScrollState()
    LaunchedEffect(current,scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll),verticalAlignment=Alignment.CenterVertically) {
        val segment:@Composable (Long?,String)->Unit={ id,name ->
            Text(name,color=if(id==current) Brown else Sepia,
                fontWeight=if(id==current) FontWeight.SemiBold else FontWeight.Normal,
                fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                modifier=Modifier.widthIn(max=228.dp).clip(actionShape)
                    .clickable(enabled=id!=current) { open(id) }.padding(horizontal=9.dp,vertical=13.dp))
        }
        segment(null,s(R.string.root))
        for(f in path) {
            Text("›",color=Muted,fontSize=19.sp)
            segment(f.id,f.name)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun RecordRow(note:Note,wide:Boolean,open:()->Unit,manage:()->Unit,
                                  location:String?=null,library:Boolean=false) {
    val s=LocalStrings.current
    Row(Modifier.fillMaxWidth().motionSource(note.id)
        .combinedClickable(onClick=open,onLongClick=manage,onLongClickLabel=s(R.string.manage_record))
        .padding(vertical=if(library) 14.dp else if(wide) 25.dp else 16.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.width(48.dp).height(60.dp).clip(RoundedCornerShape(4.dp)).background(Margin),
            contentAlignment=Alignment.Center) {
            Text(java.text.SimpleDateFormat("dd",s.language.locale).format(java.util.Date(note.created)),fontSize=21.sp,fontFamily=Mincho,color=Sepia)
            HorizontalDivider(Modifier.align(Alignment.BottomCenter).padding(horizontal=7.dp,vertical=8.dp),color=Sepia)
        }
        Column(Modifier.weight(1f).padding(horizontal=if(wide) 16.dp else 10.dp)) {
            Text(note.title,fontSize=if(wide) 21.sp else 17.sp,fontFamily=Mincho,fontWeight=FontWeight.SemiBold,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(s.date(note.created)+"  ·  "+note.label()+location?.let { "  ·  $it" }.orEmpty(),
                fontSize=13.sp,color=Muted,maxLines=2,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(top=6.dp))
        }
        Text(clock(note.duration),color=Muted,fontFamily=Mincho,fontSize=16.sp)
        if(library) IconButton(onClick=manage) { Icon(Icons.Default.MoreVert,s(R.string.manage_record),tint=Muted) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun LibraryPage(notes:List<Note>,folders:List<Folder>,current:Long?,
    back:()->Unit,navigate:(Long?)->Unit,create:()->Unit,
    open:(String)->Unit,manageNote:(Note)->Unit,manageFolder:(Folder)->Unit) {
    val s=LocalStrings.current
    val positions=rememberSaveableStateHolder()
    val counts=remember(folders,notes) {
        (folders.map { it.parentId }+notes.map { it.folderId }).groupingBy { it }.eachCount()
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
        val wide=maxWidth>=620.dp
        val compact=maxWidth<520.dp
        Column(Modifier.widthIn(max=1080.dp).fillMaxSize()
            .padding(horizontal=if(wide) 36.dp else 14.dp,vertical=if(wide) 22.dp else 8.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Back(back)
                Text(s(R.string.all_records),Modifier.weight(1f),fontFamily=Mincho,fontWeight=FontWeight.Bold,
                    fontSize=if(wide) 26.sp else 20.sp,maxLines=1)
                if(compact) IconButton(onClick=create) { Icon(Icons.Default.Add,s(R.string.new_folder),tint=Sepia) }
                else OutlinedButton(onClick=create,shape=actionShape) {
                    Icon(Icons.Default.Add,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(s(R.string.new_folder))
                }
            }
            LocationTrail(folders,current,navigate)
            HorizontalDivider(color=Rule)
            // Only the directory contents change. Keep the toolbar, trail and dock in place.
            AnimatedContent(
                targetState=current, modifier=Modifier.fillMaxWidth().weight(1f),
                transitionSpec={
                    (fadeIn(tween(155,delayMillis=45)) togetherWith fadeOut(tween(110))).using(null)
                }, label="Folder contents"
            ) { directory ->
                val children=remember(folders,directory) { folders.filter { it.parentId==directory } }
                val items=remember(notes,directory) { notes.filter { it.folderId==directory } }
                val accessibility=if(directory==current) Modifier else Modifier.clearAndSetSemantics {}
                positions.SaveableStateProvider(directory ?: "root") {
                    LazyVerticalGrid(GridCells.Adaptive(214.dp),Modifier.fillMaxSize().then(accessibility),
                        horizontalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=dockSpace())) {
                        if(children.isNotEmpty()) {
                            item(span={ GridItemSpan(maxLineSpan) }) { GroupHeading(s(R.string.folders),children.size) }
                            items(children,key={ "f"+it.id }) { folder ->
                                val menu={ manageFolder(folder) }
                                Row(Modifier.fillMaxWidth().padding(bottom=12.dp).clip(actionShape).background(Margin)
                                    .combinedClickable(onClick={ navigate(folder.id) },onLongClick=menu,
                                        onLongClickLabel=s(R.string.manage_folder)).padding(start=16.dp,top=14.dp,bottom=14.dp),
                                    verticalAlignment=Alignment.CenterVertically) {
                                    FolderMark()
                                    Column(Modifier.weight(1f).padding(start=12.dp)) {
                                        Text(folder.name,fontSize=17.sp,fontWeight=FontWeight.Medium,
                                            maxLines=1,overflow=TextOverflow.Ellipsis)
                                        Text(s.count(R.plurals.items_count,counts[folder.id] ?: 0),fontSize=13.sp,color=Muted)
                                    }
                                    IconButton(onClick=menu) { Icon(Icons.Default.MoreVert,s(R.string.manage_folder),tint=Muted) }
                                }
                            }
                        }
                        if(items.isNotEmpty()) {
                            item(span={ GridItemSpan(maxLineSpan) }) { GroupHeading(s(R.string.recordings),items.size) }
                            items(items,key={ "n"+it.id },span={ GridItemSpan(maxLineSpan) }) { note ->
                                Column {
                                    RecordRow(note,wide,{open(note.id)},{manageNote(note)},library=true)
                                    HorizontalDivider(color=Rule)
                                }
                            }
                        }
                        if(children.isEmpty() && items.isEmpty()) item(span={ GridItemSpan(maxLineSpan) }) {
                            Column(Modifier.fillMaxWidth().padding(vertical=54.dp),
                                horizontalAlignment=Alignment.CenterHorizontally) {
                                FolderMark(Modifier.size(48.dp))
                                Text(s(R.string.no_records),fontFamily=Mincho,fontSize=22.sp,
                                    modifier=Modifier.padding(top=14.dp,bottom=8.dp))
                                Text(s(R.string.move_hint),color=Muted,fontSize=14.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun GroupHeading(label:String,count:Int) {
    Text("$label   $count",color=Sepia,fontSize=14.sp,fontWeight=FontWeight.Medium,
        modifier=Modifier.padding(top=16.dp,bottom=10.dp))
}
