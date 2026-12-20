package app.kotoba

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.ui.graphics.toArgb
import java.io.File
import kotlinx.coroutines.runBlocking

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], qualifiers="w1280dp-h800dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private fun capture(name:String,check:(Bitmap)->Unit={}) {
        ui.waitForIdle()
        ui.runOnIdle {
            val view=if(name.startsWith("copy-popup") || name.startsWith("options-popup"))
                android.view.inspector.WindowInspector.getGlobalWindowViews().last { it!==ui.activity.window.decorView && it.width>0 }
                else if((name.startsWith("summary-") && name!="summary-entry") || name.startsWith("languages-dialog"))
                requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog().window).decorView
                else ui.activity.window.decorView
            val b=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(b))
            val out=File("build/screens/$name.png")
            out.parentFile!!.mkdirs()
            out.outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
            check(b)
            b.recycle()
        }
    }
    private fun bars(bottom:Int,right:Int=0) {
        ui.runOnIdle {
            val insets=WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(),Insets.of(0,24,0,0))
                .setInsets(WindowInsets.Type.navigationBars(),Insets.of(0,0,right,bottom))
                .setVisible(WindowInsets.Type.systemBars(),true)
                .build()
            ui.activity.findViewById<android.view.View>(android.R.id.content).dispatchApplyWindowInsets(insets)
        }
        ui.waitForIdle()
    }
    @Test fun landscapeBackgroundContinuesUnderBarsAndControlsMoveWithInsets() {
        ui.waitUntil(15000) { ui.onAllNodesWithText("新录音").fetchSemanticsNodes().isNotEmpty() }
        val window=ui.activity.window
        Assert.assertEquals(android.graphics.Color.TRANSPARENT,window.navigationBarColor)
        Assert.assertFalse(window.isNavigationBarContrastEnforced)
        fun footer()=ui.onNodeWithText("言笺   /   本机保存 · 使用自己的百炼密钥")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.bottom
        fun heading()=ui.onNodeWithText("最近记录")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.right
        bars(16)
        val gesture=footer()
        val right=heading()
        bars(64)
        Assert.assertEquals(48f,gesture-footer(),1f)
        capture("landscape-bars") { b ->
            for(y in listOf(0,b.height-65,b.height-1)) {
                Assert.assertEquals(Margin.toArgb(),b.getPixel(b.width/5,y))
                Assert.assertEquals(Paper.toArgb(),b.getPixel(4*b.width/5,y))
            }
        }
        bars(0,48)
        Assert.assertEquals(48f,right-heading(),1f)
        Assert.assertEquals(16f,footer()-gesture,1f)
    }
    @Test fun openReaderFollowsPolishCompletion() {
        val app=ui.activity.application as App
        ui.waitUntil(15000) { app.ready.value }
        val note=Note("ready","处理中",100,"local",1000,"polishing")
        runBlocking {
            app.dao.add(note)
            app.sound(note.id).writeBytes(wavHeader(32000)+ByteArray(32000))
            app.dao.put(Caption(note.id,0,900,"今週","这周"))
            app.dao.put(Caption(note.id,0,900,"来週","下周",polished=true))
        }
        ui.waitUntil(12000) { ui.onAllNodesWithText(note.title).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(note.title).performClick()
        ui.waitUntil(12000) { ui.onAllNodesWithText("这周").fetchSemanticsNodes().isNotEmpty() }
        runBlocking { app.dao.stage(note.id,"done") }
        ui.waitUntil(12000) { ui.onAllNodesWithText("下周").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("实时版").performClick()
        ui.waitUntil(12000) { ui.onAllNodesWithText("这周").fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun firstRunAndSettings() {
        ui.waitUntil(15000) { ui.onAllNodesWithText("新录音").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("最近记录").assertIsDisplayed()
        capture("home")
        ui.onNodeWithText("配置 API Key").performClick()
        ui.onNodeWithText("连接阿里云百炼").assertIsDisplayed()
        ui.onNodeWithText("保存设置").assertIsNotEnabled()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("新录音").assertIsDisplayed()
    }
    @Test fun liveTranslationStaysVisibleWhileJapaneseChanges() {
        val app=ui.activity.application as App
        ui.waitUntil(15000) { app.ready.value }
        val first=Live("incremental",3000,"实时转写",Slice(0,3000,"会議は来週"))
        app.current.value=first
        ui.waitUntil(12000) { ui.onAllNodesWithText("会議は来週").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("等待翻译",substring=true).assertDoesNotExist()
        app.current.value=first.copy(zh="会议在下周")
        ui.waitUntil(12000) { ui.onAllNodesWithText("会议在下周").fetchSemanticsNodes().isNotEmpty() }
        val extended=app.current.value.copy(partial=Slice(0,4300,"会議は来週の金曜日です。"))
        app.current.value=extended
        ui.waitUntil(12000) { ui.onAllNodesWithText("会議は来週の金曜日です。").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("会议在下周").assertIsDisplayed()
        ui.onNodeWithText("等待翻译",substring=true).assertDoesNotExist()
        app.current.value=extended.copy(zh="会议在下周五。")
        ui.waitUntil(12000) { ui.onAllNodesWithText("会议在下周五。").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("会议在下周").assertDoesNotExist()
    }
    private fun checkTranscriptInsets(listTag:String, controlsTag:String, bottom:Int) {
        val screen=ui.onRoot().fetchSemanticsNode().boundsInRoot
        val captions=ui.onNodeWithTag(listTag).fetchSemanticsNode().boundsInRoot
        val controls=ui.onNodeWithTag(controlsTag).fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(screen.bottom,captions.bottom,1f)
        Assert.assertEquals(bottom+7f,screen.bottom-controls.bottom,1f)
    }
    @Test fun liveCaptionsUseGestureAreaButRecordingControlsStaySafe() {
        val app=ui.activity.application as App
        awaitText("新录音")
        bars(18)
        runBlocking {
            app.dao.add(Note("live-insets","会議",10,"demo",128000,"done"))
            repeat(32) { i ->
                app.dao.put(Caption("live-insets",4000L*i,4000L*i+3900,"工程 $i","步骤 $i"))
            }
        }
        app.current.value=Live("live-insets",128000,"实时转写")
        awaitText("工程 31")
        checkTranscriptInsets("live-captions","live-controls",18)
        val stop=ui.onNodeWithText("结束录音")
        val bottom=stop.fetchSemanticsNode().boundsInRoot.bottom
        bars(62)
        checkTranscriptInsets("live-captions","live-controls",62)
        Assert.assertEquals(44f,bottom-stop.fetchSemanticsNode().boundsInRoot.bottom,1f)
        val list=ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("live-captions")))
        list.performScrollToIndex(12)
        tap("工程 12")
        val jump=ui.onNodeWithText("回到实时 ↓").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val controls=ui.onNodeWithTag("live-controls").fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(jump.top>=controls.top && jump.bottom<=controls.bottom)
        capture("live-behind-controls")
        tap("回到实时 ↓")
        awaitText("工程 31")
        ui.onNodeWithText("回到实时 ↓").assertDoesNotExist()
        val last=ui.onNodeWithText("工程 31",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(last.bottom<=ui.onNodeWithTag("live-controls").fetchSemanticsNode().boundsInRoot.top)
        bars(0,48)
        checkTranscriptInsets("live-captions","live-controls",0)
        Assert.assertTrue(stop.fetchSemanticsNode().boundsInRoot.right<=ui.onRoot().fetchSemanticsNode().boundsInRoot.right-48)
    }
    @Test
    @Config(sdk=[34],qualifiers="w711dp-h1138dp-port-mdpi")
    fun pad5PortraitUsesVerticalLayout() {
        ui.waitUntil(15000) { ui.onAllNodesWithText("配置 API Key").fetchSemanticsNodes().isNotEmpty() }
        bars(36)
        val button=ui.onNodeWithText("配置 API Key").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val records=ui.onNodeWithText("最近记录").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(button.bottom<=records.top)
        ui.onNodeWithText("言笺   /   本机保存 · 使用自己的百炼密钥").assertIsDisplayed()
        capture("pad-portrait") { b ->
            Assert.assertEquals(Margin.toArgb(),b.getPixel(b.width/3,0))
            Assert.assertEquals(Paper.toArgb(),b.getPixel(b.width/3,b.height-1))
        }
        val app=ui.activity.application as App
        app.current.value=Live("portrait",12000,"实时转写",Slice(6000,12000,"午後から会議です。"),"下午开会。")
        ui.waitUntil(12000) { ui.onAllNodesWithText("下午开会。").fetchSemanticsNodes().isNotEmpty() }
        val ja=ui.onNodeWithText("午後から会議です。",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val zh=ui.onNodeWithText("下午开会。",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(ja.bottom<=zh.top)
        ui.onNodeWithText("结束录音").assertIsDisplayed()
        checkTranscriptInsets("live-captions","live-controls",36)
        capture("pad-live-portrait")
    }
    @Test
    @Config(sdk=[34],qualifiers="w420dp-h820dp-port-mdpi")
    fun narrowScreenPairsTheLanguages() {
        val app=ui.activity.application as App
        ui.waitUntil(15000) { app.ready.value }
        app.current.value=Live("split",10000,"实时转写",Slice(6000,10000,"会議は来週"))
        ui.waitUntil(12000) { ui.onAllNodesWithText("会議は来週").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("等待翻译",substring=true).assertDoesNotExist()
        app.current.value=Live("split",12000,"实时转写",Slice(6000,12000,"会議は来週の金曜日です。"),"会议在下周五。")
        ui.waitUntil(12000) { ui.onAllNodesWithText("会议在下周五。").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("日语原文").assertDoesNotExist()
        val a=ui.onNodeWithText("会議は来週の金曜日です。",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val b=ui.onNodeWithText("会议在下周五。",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(a.bottom<=b.top)
        ui.onNodeWithText("结束").assertIsDisplayed()
        capture("narrow")
    }
    @Test fun transcriptAndReader() {
        val app=ui.activity.application as App
        ui.waitUntil(15000) { app.ready.value }
        runBlocking {
            app.dao.add(Note("test","项目周会",1700000000000,"demo",24000,"done",24000))
            app.sound("test").writeBytes(wavHeader(768000)+ByteArray(768000))
            for(v in listOf(false,true)) {
                app.dao.put(Caption("test",0,6000,"それでは、今週の進捗を確認しましょう。","我们先来看看这周的进展。",v,true))
                app.dao.put(Caption("test",6000,12000,if(v)"試作版は来週の金曜日に共有します。" else "試作版は今週の金曜日に共有します。",
                    if(v)"我们会在下周五分享原型。" else "我们会在本周五分享原型。",v,true))
                app.dao.put(Caption("test",12000,18000,"レビューは翌週の月曜日でどうでしょうか。","评审安排在之后的周一，怎么样？",v))
                app.dao.put(Caption("test",18000,24000,"午前十時なら全員参加できます。","上午十点的话，大家都能参加。",v))
            }
        }
        ui.waitUntil(15000) { ui.onAllNodesWithText("项目周会").fetchSemanticsNodes().isNotEmpty() }
        app.current.value=Live("test",24000,"实时转写")
        ui.waitUntil(15000) { ui.onAllNodesWithText("日语原文").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("结束录音").assertIsDisplayed()
        capture("live")
        app.current.value=Live()
        ui.waitUntil(15000) { ui.onAllNodesWithText("我们会在下周五分享原型。").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("我们会在下周五分享原型。").performClick()
        capture("reader")
        ui.onNodeWithText("实时版").performClick()
        ui.waitUntil(12000) { ui.onAllNodesWithText("我们会在本周五分享原型。").fetchSemanticsNodes().isNotEmpty() }
        openRecordingMenu()
        capture("options-popup-zh")
        tap("导出")
        listOf("M4A","PDF","TXT","Markdown","SRT").forEach { ui.onNodeWithText(it).assertIsDisplayed().assertIsEnabled() }
        capture("options-popup-export")
        tap("导出")
        tap("记录详情")
        awaitText("删除此记录")
        awaitText("重命名")
        awaitText("移动")
        tap("关闭")
        openRecordingMenu()
        tap("导出")
        tap("TXT")
        ui.runOnIdle {
            val intent=org.robolectric.Shadows.shadowOf(ui.activity).nextStartedActivity
            Assert.assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT,intent.action)
            Assert.assertEquals("text/plain",intent.type)
            Assert.assertEquals("项目周会-实时版.txt",intent.getStringExtra(android.content.Intent.EXTRA_TITLE))
        }
    }
    @Test @Config(sdk=[34],qualifiers="w1138dp-h711dp-land-mdpi")
    fun readerScrollsBehindBothBarsWithClearEndpoints() {
        val app=ui.activity.application as App
        awaitText("新录音")
        bars(42)
        val note=Note("glass","手仕事の記録",1700000000000,"local",128000,"done")
        runBlocking {
            app.dao.add(note)
            repeat(32) { i ->
                app.dao.put(Caption(note.id,i*4000L,i*4000L+3800,"工程 $i","第 ${i+1} 道工序",true))
            }
        }
        tap(note.title)
        awaitText("工程 0")
        fun bounds(tag:String)=ui.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        fun row(i:Int)=ui.onNodeWithText("工程 $i",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val header=bounds("reader-header")
        val player=bounds("reader-player")
        val scroll=bounds("reader-captions")
        checkTranscriptInsets("reader-captions","reader-player",42)
        Assert.assertTrue(scroll.top<header.top && scroll.bottom>player.bottom)
        Assert.assertTrue(row(0).top>=header.bottom)
        ui.onNodeWithText("精校版").assertIsSelected()
        ui.onNodeWithText("实时版").assertIsNotSelected()
        val list=ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("reader-captions")))
        list.performScrollToIndex(12)
        ui.waitForIdle()
        Assert.assertTrue(row(11).top<header.bottom && row(11).bottom>header.top)
        Assert.assertEquals(header,bounds("reader-header"))
        Assert.assertEquals(player,bounds("reader-player"))
        capture("glass-reader-middle")
        list.performScrollToIndex(31)
        ui.waitForIdle()
        Assert.assertTrue(row(31).bottom<=player.top)
        capture("glass-reader-last")
    }

    @Test fun recordingMenuOpensFromButtonAndFinishesClosingBeforeDetails() {
        val app=ui.activity.application as App
        awaitText("新录音")
        val note=Note("reveal","菜单开合",10,"local",3000,"done")
        runBlocking { app.dao.add(note) }
        tap(note.title)
        awaitText("精校版")
        fun card()=ui.onNodeWithTag("recording-menu-paper").fetchSemanticsNode().boundsInRoot
        fun frames(count:Int) {
            repeat(count) { ui.mainClock.advanceTimeByFrame(); ui.waitForIdle() }
        }
        ui.mainClock.autoAdvance=false
        try {
            ui.onNodeWithContentDescription("记录选项").performClick()
            frames(7)
            val opening=card()
            capture("options-popup-opening")
            frames(16)
            val full=card()
            Assert.assertTrue(opening.width<full.width && opening.left>full.left)
            Assert.assertTrue(opening.top<full.top)
            ui.onNodeWithText("记录详情").performClick()
            frames(6)
            val closing=card()
            Assert.assertTrue(closing.width<full.width && closing.left>full.left)
            Assert.assertTrue(closing.top<full.top)
            capture("options-popup-closing")
            ui.onNodeWithText("删除此记录").assertDoesNotExist()
            // Another activation while closing must not replace the first action.
            ui.onNodeWithText("总结").performClick()
            frames(14)
        } finally { ui.mainClock.autoAdvance=true }
        awaitText("删除此记录")
        ui.onNode(isPopup()).assertDoesNotExist()
        ui.onNodeWithText("录音总结").assertDoesNotExist()
        tap("关闭")
        openRecordingMenu()
        tap("导出")
        ui.onNodeWithText("SRT").assertIsDisplayed()
        ui.mainClock.autoAdvance=false
        try {
            val full=card()
            ui.onNode(isPopup()).performTouchInput { click(androidx.compose.ui.geometry.Offset(3f,3f)) }
            frames(6)
            Assert.assertTrue(card().width<full.width)
            ui.onNodeWithText("M4A").assertExists()
            frames(14)
        } finally { ui.mainClock.autoAdvance=true }
        ui.onNode(isPopup()).assertDoesNotExist()
        openRecordingMenu()
        ui.onNodeWithText("M4A").assertDoesNotExist()
    }

    @Test fun exportMenuSlidesBothWaysInsideOneFixedWindow() {
        val app=ui.activity.application as App
        awaitText("新录音")
        val note=Note("export-motion","导出过渡",10,"local",2000,"done")
        runBlocking { app.dao.add(note) }
        tap(note.title)
        awaitText("精校版")
        openRecordingMenu()

        fun left(label:String)=ui.onNodeWithText(label,useUnmergedTree=true)
            .fetchSemanticsNode().boundsInRoot.left
        val window=ui.onNode(isPopup()).fetchSemanticsNode().boundsInRoot
        val blur=ui.onNodeWithTag("recording-menu-backdrop",useUnmergedTree=true)
        val sample=blur.getUnclippedBoundsInRoot()
        fun height(name:String):Float {
            Assert.assertEquals(window,ui.onNode(isPopup()).fetchSemanticsNode().boundsInRoot)
            // A moving or scaled blur would shift the transcript under the menu.
            Assert.assertEquals(sample,blur.getUnclippedBoundsInRoot())
            // Measure the visible clip, not the unchanged full-size layer.
            var rows=0
            capture("options-popup-$name") { bitmap ->
                rows=(0 until bitmap.height).count { y ->
                    android.graphics.Color.alpha(bitmap.getPixel(bitmap.width/2,y)) > 96
                }
            }
            return rows.toFloat()
        }
        fun halfway(name:String,label:String):Pair<Float,Float> {
            ui.mainClock.autoAdvance=false
            try {
                ui.onNodeWithText("导出").performClick()
                repeat(2) { ui.mainClock.advanceTimeByFrame(); ui.waitForIdle() }
                ui.mainClock.advanceTimeBy(96)
                val middle=left(label) to height(name)
                // Tap the incoming row while it is still moving.
                ui.onNodeWithText(label).performTouchInput { click() }
                return middle
            } finally {
                ui.mainClock.advanceTimeBy(300)
                ui.mainClock.autoAdvance=true
                ui.waitForIdle()
            }
        }
        val menuLeft=left("总结")
        val small=height("main")
        val (enterX,enterH)=halfway("enter","M4A")
        val large=height("formats")
        Assert.assertEquals(large,with(ui.density){ (sample.bottom-sample.top).toPx() },1f)
        Assert.assertTrue(enterX>left("M4A"))
        Assert.assertTrue(enterH>small && enterH<large)
        ui.runOnIdle {
            Assert.assertNull(org.robolectric.Shadows.shadowOf(ui.activity).nextStartedActivity)
        }
        ui.onNodeWithText("总结").assertDoesNotExist()
        val (backX,backH)=halfway("return","总结")
        Assert.assertTrue(backX<menuLeft)
        Assert.assertTrue(backH>small && backH<large)
        Assert.assertEquals(small,height("restored"),1f)
        Assert.assertEquals(menuLeft,left("总结"),1f)
        ui.onNodeWithText("M4A").assertDoesNotExist()
        ui.onNodeWithText("记录详情").assertIsDisplayed()
        // The reserved space under the closed page behaves like a tap outside.
        ui.onNode(isPopup()).performTouchInput {
            click(androidx.compose.ui.geometry.Offset(center.x,(small+large)/2f))
        }
        awaitGone("记录详情")
        ui.runOnIdle {
            Assert.assertNull(org.robolectric.Shadows.shadowOf(ui.activity).nextStartedActivity)
        }
    }
    private fun openRecordingMenu() {
        ui.onNodeWithText("导出").assertDoesNotExist()
        ui.onNodeWithText("总结").assertDoesNotExist()
        ui.onNodeWithContentDescription("记录选项").assertIsDisplayed().performClick()
        awaitText("总结")
        awaitText("导出")
        awaitText("记录详情")
    }

    private fun awaitText(text:String) {
        ui.waitUntil(12000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(text).assertIsDisplayed()
    }
    private fun awaitGone(text:String) {
        ui.waitUntil(12000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }
    private fun tap(text:String) {
        awaitText(text)
        ui.onNodeWithText(text).performClick()
    }
    private fun hold(text:String) {
        awaitText(text)
        ui.onNodeWithText(text).performTouchInput { longClick() }
        awaitText("移动")
    }

    @Test fun organizeFromRecentAndFromFolder() {
        val app=ui.activity.application as App
        val id="organize"
        awaitText("新录音")
        runBlocking {
            app.dao.add(Note(id,"未归类录音",1733200000000,"local",36000,"done"))
            app.library.create("语言学习",null)
            app.library.create("项目会议",null)
            app.library.create("讲座",null)
        }
        hold("未归类录音")
        tap("重命名")
        ui.onNode(hasSetTextAction()).performTextReplacement("研究室周会")
        tap("保存")
        awaitGone("重命名记录")
        tap("记录")
        awaitText("研究室周会")
        capture("folders")
        hold("研究室周会")
        tap("移动")
        ui.onNodeWithText("移动到这里").assertIsNotEnabled()
        ui.onAllNodesWithText("项目会议").onLast().performClick()
        tap("移动到这里")
        awaitGone("移动到这里")
        awaitGone("研究室周会")
        tap("项目会议")
        awaitText("研究室周会")
        hold("研究室周会")
        tap("移动")
        ui.onAllNodesWithText("根目录").onLast().performClick()
        tap("移动到这里")
        awaitGone("移动到这里")
        awaitGone("研究室周会")
        tap("根目录")
        awaitText("研究室周会")
        Assert.assertNull(runBlocking { app.dao.get(id)!!.folderId })
    }

    @Test fun folderFadeKeepsToolbarAndRestoresParentScroll() {
        val app=ui.activity.application as App
        awaitText("新录音")
        runBlocking {
            repeat(48) { i ->
                val id=app.library.create("资料 "+i.toString().padStart(2,'0'),null)
                if(i==32) {
                    app.library.create("学习计划",id)
                    app.dao.add(Note("fade","日语会话",1,"fixture",15000,"done",folderId=id))
                }
            }
        }
        tap("记录")
        awaitText("资料 00")
        ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("资料 00"))).performScrollToIndex(33)
        val folder=ui.onNodeWithText("资料 32").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val header=ui.onNodeWithText("全部记录").fetchSemanticsNode().boundsInRoot
        fun sample(name:String):Int {
            var pixel=0
            capture(name) { b -> pixel=b.getPixel(folder.left.toInt()+9,folder.center.y.toInt()) }
            return pixel
        }
        val full=sample("directory-before")
        Assert.assertEquals(Margin.toArgb(),full)
        fun halfway(name:String, action:()->Unit) {
            ui.mainClock.autoAdvance=false
            try {
                action()
                repeat(2) { ui.mainClock.advanceTimeByFrame(); ui.waitForIdle() }
                ui.mainClock.advanceTimeBy(64)
                Assert.assertEquals(header,ui.onNodeWithText("全部记录").fetchSemanticsNode().boundsInRoot)
                val color=sample(name)
                Assert.assertNotEquals(full,color)
                Assert.assertNotEquals(Paper.toArgb(),color)
                ui.mainClock.advanceTimeBy(300)
            } finally { ui.mainClock.autoAdvance=true }
        }
        halfway("directory-open") { ui.onNodeWithText("资料 32").performClick() }
        awaitText("日语会话")
        tap("学习计划")
        awaitGone("日语会话")
        tap("资料 32")
        awaitText("日语会话")
        halfway("directory-return") { ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() } }
        awaitGone("日语会话")
        Assert.assertEquals(folder,ui.onNodeWithText("资料 32").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun folderCreationRenameAndDeleteKeepContents() {
        val app=ui.activity.application as App
        awaitText("新录音")
        tap("记录")
        tap("新建文件夹")
        ui.onNode(hasSetTextAction()).performTextInput("新分组")
        tap("创建")
        awaitGone("创建")
        hold("新分组")
        tap("重命名")
        ui.onNode(hasSetTextAction()).performTextReplacement("专题")
        tap("保存")
        awaitGone("重命名文件夹")
        runBlocking {
            val id=app.dao.folderList().single().id
            app.dao.add(Note("inside","讨论",1,"local",13000,"done",folderId=id))
        }
        hold("专题")
        tap("删除")
        tap("确认删除")
        awaitGone("删除文件夹？")
        awaitText("讨论")
        Assert.assertNull(runBlocking { app.dao.get("inside")!!.folderId })
    }

    @Test fun deleteRequiresConfirmationAndRemovesBothVersionsAndAudio() {
        val app=ui.activity.application as App
        val id="remove-fixture"
        // A Robolectric activity may be created without AndroidX Startup providers.
        if(!androidx.work.WorkManager.isInitialized()) {
            androidx.work.WorkManager.initialize(app,androidx.work.Configuration.Builder().build())
        }
        androidx.work.WorkManager.getInstance(app)
        awaitText("新录音")
        runBlocking {
            app.dao.add(Note(id,"可删除的样例",1,"fixture",1000,"done"))
            app.sound(id).writeBytes(wavHeader(32000)+ByteArray(32000))
            for(v in listOf(false,true)) app.dao.put(Caption(id,0,1000,"音","声音",v))
            app.dao.addGap(Gap(id,200,400))
        }
        hold("可删除的样例")
        tap("删除")
        tap("取消")
        awaitGone("确认删除")
        Assert.assertTrue(app.sound(id).exists())
        hold("可删除的样例")
        tap("删除")
        tap("确认删除")
        awaitGone("可删除的样例")
        ui.waitUntil(6000) { !app.sound(id).exists() }
        runBlocking {
            Assert.assertNull(app.dao.get(id))
            Assert.assertNull(app.dao.gap(id))
            for(v in listOf(false,true)) Assert.assertTrue(app.dao.range(id,v,0,2000).isEmpty())
        }
    }

    @Test fun stopPromptsAtRootAndSupportsInlineFolderCreation() {
        val app=ui.activity.application as App
        awaitText("新录音")
        val id="new-clip"
        app.current.value=Live(id,1000)
        awaitText("结束录音")
        runBlocking {
            app.dao.add(Note(id,"今日录音",1,"fixture"))
            app.sound(id).writeBytes(wavHeader(32000)+ByteArray(32000))
            app.dao.finishRecording(id,1000)
        }
        app.current.value=Live()
        awaitText("保存位置")
        awaitText("根目录")
        tap("新建文件夹")
        ui.onNode(hasSetTextAction()).performTextInput("设计")
        tap("创建")
        awaitText("设计")
        tap("保存到这里")
        awaitGone("保存位置")
        runBlocking {
            val item=app.dao.get(id)!!
            Assert.assertFalse(item.needsLocation)
            Assert.assertEquals(app.dao.folderList().single().id,item.folderId)
            Assert.assertEquals("waiting",item.stage)
        }
    }

    @Test
    @Config(sdk=[34],qualifiers="w420dp-h820dp-port-mdpi")
    fun moveFolderOnNarrowScreenPreservesNestedRecording() {
        val app=ui.activity.application as App
        awaitText("新录音")
        runBlocking {
            val child=app.library.create("讲座",null)
            app.library.create("存档",null)
            app.dao.add(Note("nested","周五报告",4,"local",5000,"done",folderId=child))
        }
        tap("记录")
        hold("讲座")
        tap("移动")
        ui.onAllNodesWithText("存档").onLast().performClick()
        tap("移动到这里")
        awaitGone("移动到这里")
        awaitGone("讲座")
        tap("存档")
        tap("讲座")
        awaitText("周五报告")
        capture("folder-narrow")
        tap("根目录")
        awaitGone("周五报告")
        awaitText("存档")
    }

    @Test fun backgroundStopOffersRootWithoutNeedingLiveScreen() {
        val app=ui.activity.application as App
        awaitText("新录音")
        runBlocking {
            app.dao.add(Note("bg","来自通知",3,"local"))
            app.sound("bg").writeBytes(wavHeader(32000)+ByteArray(32000))
            app.dao.finishRecording("bg",1000)
            app.dao.stage("bg","done")
        }
        awaitText("保存位置")
        tap("保存到这里")
        awaitGone("保存位置")
        val note=runBlocking { app.dao.get("bg")!! }
        Assert.assertFalse(note.needsLocation)
        Assert.assertNull(note.folderId)
        Assert.assertEquals("done",note.stage)
    }

    @Test fun recordingExpandsFromButtonWithoutObscuringTheListBeforehand() {
        val app=ui.activity.application as App
        awaitText("新录音")
        // No microphone, foreground service or API connection in this fixture.
        app.credentials.value=Credentials("fixture-only","","local")
        awaitText("开始录音")
        capture("motion-home")
        ui.mainClock.autoAdvance=false
        try {
            ui.runOnIdle { app.current.value=Live("animated",3000,"实时转写") }
            repeat(4) { ui.mainClock.advanceTimeByFrame();ui.waitForIdle() }
            ui.mainClock.advanceTimeBy(80)
            capture("motion-mic-start")
            ui.mainClock.advanceTimeBy(80)
            capture("motion-mic-open")
            ui.mainClock.advanceTimeBy(550)
        } finally { ui.mainClock.autoAdvance=true }
        awaitText("结束录音")
        ui.onNodeWithText("主页").assertDoesNotExist()
        ui.onNodeWithText("新录音").assertDoesNotExist()
        capture("motion-live")
    }

    @Test fun recordShrinksBackToItsActualScrolledPosition() {
        val app=ui.activity.application as App
        awaitText("新录音")
        runBlocking {
            repeat(21) { index ->
                val item=Note("motion-$index","会議 $index",1700000000000L+index*1000000,"local",1000,"done")
                app.dao.add(item)
                app.sound(item.id).writeBytes(wavHeader(32000)+ByteArray(32000))
                app.dao.put(Caption(item.id,0,800,"おはようございます。","早上好。",true))
            }
        }
        tap("记录")
        awaitText("会議 20")
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(12)
        val name="会議 7"
        awaitText(name)
        val before=ui.onNodeWithText(name).fetchSemanticsNode().boundsInRoot
        tap("设置")
        awaitText("偏好设置")
        tap("记录")
        awaitText(name)
        Assert.assertEquals(before,ui.onNodeWithText(name).fetchSemanticsNode().boundsInRoot)
        capture("nav-library")
        ui.mainClock.autoAdvance=false
        try {
            ui.onNodeWithText(name).performClick()
            repeat(3) { ui.mainClock.advanceTimeByFrame();ui.waitForIdle() }
            ui.mainClock.advanceTimeBy(110)
            capture("motion-open")
            ui.mainClock.advanceTimeBy(500)
        } finally { ui.mainClock.autoAdvance=true }
        awaitText("早上好。")
        ui.onNodeWithText("记录").assertDoesNotExist()
        ui.mainClock.autoAdvance=false
        try {
            ui.onNodeWithContentDescription("返回").performClick()
            repeat(3) { ui.mainClock.advanceTimeByFrame();ui.waitForIdle() }
            ui.mainClock.advanceTimeBy(96)
            capture("motion-close")
            ui.mainClock.advanceTimeBy(420)
        } finally { ui.mainClock.autoAdvance=true }
        awaitText(name)
        ui.onNodeWithText("早上好。").assertDoesNotExist()
        Assert.assertEquals(before,ui.onNodeWithText(name).fetchSemanticsNode().boundsInRoot)
        tap(name)
        awaitText("早上好。")
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        awaitText(name)
        ui.onNodeWithText("早上好。").assertDoesNotExist()
        Assert.assertEquals(before,ui.onNodeWithText(name).fetchSemanticsNode().boundsInRoot)
    }

    @Test fun dockSlidesPagesWhileTheButtonsStayInPlace() {
        awaitText("新录音")
        bars(40)
        val dock=ui.onNodeWithText("主页").assertIsSelected().fetchSemanticsNode().boundsInRoot
        val home=ui.onNodeWithText("最近记录",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(dock.bottom<ui.activity.window.decorView.height-40)
        ui.mainClock.autoAdvance=false
        try {
            ui.onNodeWithText("记录").performClick()
            repeat(3) { ui.mainClock.advanceTimeByFrame(); ui.waitForIdle() }
            ui.mainClock.advanceTimeBy(96)
            val mid=ui.onNodeWithText("最近记录",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
            Assert.assertTrue(mid.right<home.right && mid.right>0f)
            Assert.assertEquals(dock,ui.onNodeWithText("主页").fetchSemanticsNode().boundsInRoot)
            capture("nav-midway")
            ui.mainClock.advanceTimeBy(450)
        } finally { ui.mainClock.autoAdvance=true }
        ui.onNodeWithText("记录").assertIsSelected()
        awaitText("根目录")
        tap("设置")
        ui.onNodeWithText("设置").assertIsSelected()
        awaitText("偏好设置")
        capture("nav-settings")
        ui.onNodeWithText("毛玻璃效果").assertIsOn().performClick()
        ui.onNodeWithText("毛玻璃效果").assertIsOff().performClick()
        tap("管理 API Key")
        awaitText("连接阿里云百炼")
        tap("取消")
        awaitGone("连接阿里云百炼")
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        awaitText("新录音")
        ui.onNodeWithText("主页").assertIsSelected()
    }

    @Test
    @Config(sdk=[34],qualifiers="w320dp-h640dp-port-mdpi")
    fun narrowDockAndInterruptedNavigationKeepTheFolder() {
        val app=ui.activity.application as App
        awaitText("新录音")
        runBlocking { app.library.create("项目",null) }
        bars(32)
        capture("nav-narrow")
        for(title in listOf("主页","记录","设置")) {
            val rect=ui.onNodeWithText(title).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            Assert.assertTrue(rect.width>=48 && rect.height>=48)
        }
        tap("记录")
        tap("项目")
        awaitText("这里还没有记录")
        ui.mainClock.autoAdvance=false
        try {
            for(title in listOf("主页","设置","主页","记录")) {
                ui.onNodeWithText(title).performClick()
                ui.mainClock.advanceTimeBy(96)
            }
            ui.mainClock.advanceTimeBy(650)
        } finally { ui.mainClock.autoAdvance=true }
        awaitText("这里还没有记录")
        ui.onNodeWithText("记录").assertIsSelected()
        tap("设置")
        ui.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        val control=ui.onNodeWithText("毛玻璃效果").assertIsDisplayed()
        Assert.assertTrue(control.fetchSemanticsNode().boundsInRoot.bottom <
            ui.onNodeWithText("设置").fetchSemanticsNode().boundsInRoot.top)
        capture("nav-narrow-settings")
        tap("记录")
        awaitText("这里还没有记录")
    }

    @Test
    @Config(sdk=[34],qualifiers="w1138dp-h711dp-land-mdpi")
    fun settingsScrollBehindDockAndSystemBarButLastSwitchCanClearBoth() {
        awaitText("新录音")
        bars(48)
        tap("设置")
        awaitText("偏好设置")
        val viewport=ui.onNode(hasScrollAction())
        val window=ui.activity.window.decorView
        val dock=ui.onNodeWithText("设置").fetchSemanticsNode().boundsInRoot
        val blur=ui.onNodeWithText("毛玻璃效果")
        val row=blur.fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(window.height.toFloat(),viewport.fetchSemanticsNode().boundsInRoot.bottom,1f)
        Assert.assertTrue("row=$row dock=$dock",row.bottom>dock.top && row.top<dock.bottom)
        capture("settings-under-dock")
        ui.onNodeWithText("设置").performTouchInput { click() }
        blur.assertIsOn()
        viewport.performTouchInput { swipeUp() }
        Assert.assertEquals(dock,ui.onNodeWithText("设置").fetchSemanticsNode().boundsInRoot)
        Assert.assertTrue(blur.fetchSemanticsNode().boundsInRoot.bottom<dock.top)
        capture("settings-above-dock")
        blur.performTouchInput { click() }
        blur.assertIsOff()
        blur.performTouchInput { click() }
        blur.assertIsOn()
        bars(12,40)
        viewport.performTouchInput { swipeDown() }
        Assert.assertEquals(window.height.toFloat(),viewport.fetchSemanticsNode().boundsInRoot.bottom,1f)
        viewport.performTouchInput { swipeUp() }
        Assert.assertTrue(blur.fetchSemanticsNode().boundsInRoot.bottom<
            ui.onNodeWithText("设置").fetchSemanticsNode().boundsInRoot.top)
    }

    @Test fun pressingDockDoesNotDarkenButton() {
        awaitText("新录音")
        val tab=ui.onNodeWithText("记录")
        val bounds=tab.fetchSemanticsNode().boundsInRoot
        fun pixels(b:Bitmap):IntArray {
            val width=bounds.width.toInt()
            val height=bounds.height.toInt()
            return IntArray(width*height).also {
                b.getPixels(it,0,width,bounds.left.toInt(),bounds.top.toInt(),width,height)
            }
        }
        lateinit var idle:IntArray
        capture("dock-idle") { idle=pixels(it) }
        ui.mainClock.autoAdvance=false
        try {
            tab.performTouchInput { down(center) }
            ui.mainClock.advanceTimeBy(250)
            capture("dock-pressed") { Assert.assertArrayEquals(idle,pixels(it)) }
            tab.performTouchInput { up() }
            ui.mainClock.advanceTimeBy(600)
        } finally { ui.mainClock.autoAdvance=true }
        awaitText("全部记录")
        tab.assertIsSelected()
    }

    @Test fun speechLanguageChoicePersistsAndOldRecordsKeepTheirOwnLanguages() {
        val app=ui.activity.application as App
        awaitText("新录音")
        capture("languages-home")
        tap("日语 → 中文")
        awaitText("录音语言")
        fun source(code:String)=ui.onNodeWithTag("source-"+code)
        fun target(code:String)=ui.onNodeWithTag("target-"+code)
        source("ja").assertIsOn()
        target("ja").assertIsNotEnabled()
        target("zh").assertIsSelected()
        source("en").performClick()
        target("en").assertIsNotEnabled()
        awaitText("日语 + 英语 → 中文")
        capture("languages-dialog-mixed")
        source("zh").performClick()
        target("zh").assertIsNotEnabled()
        target("zh_tw").assertIsNotEnabled()
        ui.onNodeWithText("确定").assertIsNotEnabled()
        capture("languages-dialog-conflict")
        target("ko").performClick()
        source("fr").performScrollTo().performClick()
        source("ko").assertIsNotEnabled()
        tap("确定")
        awaitText("日语 + 英语 + 中文 + 法语 → 韩语")
        Assert.assertEquals("ja,en,zh,fr>ko",SpeechLanguages.load(app).encode())
        ui.activityRule.scenario.recreate()
        tap("日语 + 英语 + 中文 + 法语 → 韩语")
        source("auto").performClick()
        source("ja").assertIsOff()
        target("ja").assertIsEnabled().performClick()
        tap("取消")
        tap("日语 + 英语 + 中文 + 法语 → 韩语")
        source("auto").performClick()
        source("en").performClick()
        target("ja").performClick()
        tap("确定")
        awaitText("英语 → 日语")
        Assert.assertEquals("en>ja",SpeechLanguages.load(app).encode())
        runBlocking {
            app.dao.add(Note("direction","保留旧记录",1,"local",3000,"done"))
            app.dao.put(Caption("direction",0,3000,"来週です。","下周。",true))
        }
        tap("保留旧记录")
        awaitText("日语原文")
        awaitText("中文译文")
        ui.onNodeWithContentDescription("返回").performClick()
        awaitText("英语 → 日语")
        app.current.value=Live("meeting",2000,"实时转写",Slice(0,2000,"Hello."),"こんにちは。",languages=SpeechLanguages.load(app))
        awaitText("英语原文")
        awaitText("日语译文")
        capture("languages-live")
    }

    @Test @Config(sdk=[34],qualifiers="w320dp-h640dp-port-mdpi")
    fun speechLanguageChoiceOnSmallWindowSupportsAutoAndOneTarget() {
        val app=ui.activity.application as App
        tap("日语 → 中文")
        awaitText("录音语言")
        ui.onNodeWithTag("source-auto").performClick()
        tap("译文语言")
        ui.onNodeWithTag("target-en").performClick()
        ui.onNodeWithTag("target-en").assertIsSelected()
        ui.onNodeWithTag("target-zh").assertIsNotSelected()
        capture("languages-dialog-narrow")
        tap("确定")
        awaitText("自动识别 → 英语")
        Assert.assertEquals("auto>en",SpeechLanguages.load(app).encode())
        tap("自动识别 → 英语")
        ui.onNodeWithTag("source-en").performClick()
        ui.onNodeWithText("确定").assertDoesNotExist()
        ui.onAllNodesWithText("译文语言").onLast().performClick()
        ui.onNodeWithTag("target-en").assertIsNotEnabled()
        ui.onNodeWithTag("target-zh").performClick()
        tap("确定")
        awaitText("英语 → 中文")
    }

    @Test fun switchingUiLanguageDoesNotChangeRecordingsOrCaptions() {
        val app=ui.activity.application as App
        awaitText("新录音")
        ui.onNodeWithText("全部记录",substring=true).assertDoesNotExist()
        val fixture=Note("language","部会 · 讨论",1000,"local",2300,"done")
        runBlocking {
            app.dao.add(fixture)
            app.dao.put(Caption(fixture.id,0,1750,"来週の金曜日です。","下周五。",true))
        }
        tap("设置")
        ui.onNodeWithText("简体中文").assertIsSelected()
        tap("English")
        awaitText("Preferences")
        ui.onNodeWithText("English").assertIsSelected()
        Assert.assertEquals(UiLanguage.English,UiLanguage.load(app))
        capture("settings-en")
        tap("Manage API key")
        awaitText("Connect to Model Studio")
        tap("Cancel")
        tap("Home")
        awaitText("Recent recordings")
        awaitText("Japanese → Chinese")
        capture("home-en")
        tap("Japanese → Chinese")
        awaitText("Recording languages")
        ui.onNodeWithTag("source-en").performClick()
        ui.onNodeWithTag("target-ja").assertIsNotEnabled()
        awaitText("Japanese + English → Chinese")
        capture("languages-dialog-en")
        tap("Cancel")
        awaitText("Japanese → Chinese")
        tap("Library")
        awaitText("All recordings")
        tap("New folder")
        awaitText("Folder name")
        tap("Cancel")
        tap(fixture.title)
        awaitText("Reviewed")
        awaitText("来週の金曜日です。")
        awaitText("下周五。")
        capture("reader-en")
        ui.onNodeWithContentDescription("Recording options").performClick()
        awaitText("Summary")
        awaitText("Export")
        capture("options-popup-en")
        tap("Recording details")
        tap("Close")
        ui.onNodeWithText("下周五。").performTouchInput { longClick() }
        tap("Copy")
        awaitText("Copy translation only")
        capture("copy-popup-en")
        tap("Copy original only")
        expectClipboard("来週の金曜日です。")
        ui.onNodeWithContentDescription("Back").performClick()
        tap("Settings")
        tap("日本語")
        awaitText("環境設定")
        Assert.assertEquals(UiLanguage.Japanese,UiLanguage.load(app))
        capture("settings-ja")
        tap("記録")
        awaitText("すべての記録")
        awaitText(fixture.title)
        capture("library-ja")
        tap(fixture.title)
        awaitText("来週の金曜日です。")
        ui.onNodeWithContentDescription("記録のオプション").performClick()
        awaitText("要約")
        awaitText("書き出す")
        capture("options-popup-ja")
        tap("記録の詳細")
        tap("閉じる")
        ui.onNodeWithContentDescription("戻る").performClick()
        tap("ホーム")
        awaitText("新規録音")
        capture("home-ja")
        tap("日本語 → 中国語")
        awaitText("録音言語")
        ui.onNodeWithTag("source-en").performClick()
        ui.onNodeWithTag("target-en").assertIsNotEnabled()
        capture("languages-dialog-ja")
        tap("キャンセル")
        app.current.value=Live("ui-lang",1500,"本地录音中 · 等待重连",Slice(0,1500,"原文"),"译文")
        awaitText("端末に録音中 · 再接続待ち")
        awaitText("録音を終了")
        awaitText("原文")
        awaitText("译文")
        capture("live-ja")
        ui.onNodeWithText("译文").performTouchInput { longClick() }
        tap("コピー")
        awaitText("原文と訳文をコピー")
        capture("copy-popup-ja")
        tap("訳文のみコピー")
        expectClipboard("译文")
    }

    @Test
    @Config(sdk=[34],qualifiers="w320dp-h640dp-port-mdpi")
    fun languageCanBeChangedBackOnSmallWindows() {
        awaitText("新录音")
        tap("设置")
        tap("English")
        awaitText("App language")
        capture("narrow-en-settings")
        tap("Home")
        awaitText("Set up API key")
        capture("narrow-en-home")
        tap("Settings")
        tap("日本語")
        awaitText("表示言語")
        capture("narrow-ja-settings")
        tap("ホーム")
        awaitText("新規録音")
        capture("narrow-ja-home")
        tap("設定")
        tap("简体中文")
        awaitText("界面语言")
        tap("主页")
        awaitText("最近记录")
    }

    @Test fun selectedLanguageSurvivesActivityRecreation() {
        awaitText("新录音")
        tap("设置")
        tap("日本語")
        awaitText("環境設定")
        ui.activityRule.scenario.recreate()
        awaitText("環境設定")
        ui.onNodeWithText("日本語").assertIsSelected()
        tap("English")
        awaitText("Preferences")
        ui.activityRule.scenario.recreate()
        awaitText("Preferences")
        ui.onNodeWithText("English").assertIsSelected()
        tap("简体中文")
        awaitText("偏好设置")
    }

    @Test fun localizedMessagesKeepCodesTimesAndNumericArguments() {
        val app=ui.activity.application as App
        val en=UiText(app,UiLanguage.English)
        val ja=UiText(app,UiLanguage.Japanese)
        Assert.assertEquals("Reviewing 58%",en(R.string.progress,58L))
        Assert.assertEquals("1 item",en.count(R.plurals.items_count,1))
        Assert.assertEquals("2 items",en.count(R.plurals.items_count,2))
        Assert.assertEquals("2 件",ja.count(R.plurals.items_count,2))
        Assert.assertEquals("Connecting",en.status("正在连接"))
        Assert.assertEquals("00:31 Microphone interrupted. Recovery attempted.",en.status("00:31 附近麦克风中断，已尝试恢复"))
        val problem=en.status("精校转写 · "+readable(ApiFault(403,"AllocationQuota.FreeTierOnly")))
        Assert.assertTrue(problem.startsWith("Final transcription · Free quota"))
        Assert.assertTrue(problem.endsWith("(HTTP 403 · AllocationQuota.FreeTierOnly)"))
        Assert.assertEquals("用語集",en.status("用語集"))
        Assert.assertEquals("マイク録音",ja(R.string.channel))
    }

    private fun selectCaption(text: String) {
        awaitText(text)
        ui.onNodeWithText(text).performTouchInput { longClick() }
        awaitText("已选 1 段")
        ui.onNodeWithText(text).assertIsSelected()
    }

    private fun expectClipboard(expected: String) {
        ui.runOnIdle {
            val manager = ui.activity.getSystemService(android.content.ClipboardManager::class.java)
            Assert.assertEquals(expected, manager?.primaryClip?.getItemAt(0)?.text?.toString())
        }
    }

    @Test fun copyChosenCaptionsInTimeOrderFromEitherColumn() {
        val app = ui.activity.application as App
        awaitText("新录音")
        val note = Note("copy", "复制测试", 1, "fixture", 24000, "done")
        val first = Caption(note.id, 0, 7300, "会議を始めます。", "我们开始开会吧。", true)
        val second = Caption(note.id, 8000, 12000, "資料はありますか。", "有资料吗？", true)
        val third = Caption(note.id, 14000, 22000, "こちらをご覧ください。", "请看这里。", true)
        runBlocking {
            app.dao.add(note)
            listOf(third, second, first).forEach { app.dao.put(it) }
            app.dao.put(first.copy(polished=false, ja="未修正", zh="实时文本"))
        }
        tap(note.title)
        selectCaption(third.zh)
        ui.onNodeWithText(first.ja).performTouchInput { click() }
        awaitText("已选 2 段")
        ui.onNodeWithText(first.zh).assertIsSelected()
        ui.onNodeWithText(second.ja).assertIsNotSelected()
        ui.onAllNodesWithText("00:00").assertCountEquals(2)
        capture("caption-selection")
        tap("复制")
        awaitText("同时复制原文和译文")
        capture("copy-popup")
        tap("同时复制原文和译文")
        awaitText("精校版")
        expectClipboard(first.ja+"\n"+first.zh+"\n\n"+third.ja+"\n"+third.zh)
        selectCaption(second.ja)
        tap("全选")
        awaitText("已选 3 段")
        tap(second.zh)
        awaitText("已选 2 段")
        tap("复制")
        tap("仅复制原文")
        expectClipboard(first.ja+"\n"+third.ja)
        selectCaption(second.zh)
        tap(third.ja)
        tap("复制")
        tap("仅复制译文")
        expectClipboard(second.zh+"\n"+third.zh)
        tap("实时版")
        selectCaption("未修正")
        tap("实时文本")
        awaitText("精校版")
        selectCaption("实时文本")
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        awaitText("精校版")
        awaitText("未修正")
        expectClipboard(second.zh+"\n"+third.zh)
    }

    @Test fun copyOffScreenSegmentsWithMissingTranslations() {
        val app = ui.activity.application as App
        awaitText("新录音")
        val note = Note("copy-scroll", "长录音", 1, "fixture", 120000, "done")
        runBlocking {
            app.dao.add(note)
            repeat(30) { i ->
                app.dao.put(Caption(note.id, 4000L*i, 4000L*i+3200, "原文$i",
                    if(i==29) "" else "译文$i", true))
            }
        }
        tap(note.title)
        selectCaption("原文0")
        ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("原文0"))).performScrollToIndex(29)
        tap("原文29")
        awaitText("已选 2 段")
        tap("复制")
        awaitText("1 段暂无译文")
        tap("同时复制原文和译文")
        expectClipboard("原文0\n译文0\n\n原文29")
        selectCaption("译文0")
        tap("全选")
        awaitText("已选 30 段")
        tap("复制")
        tap("仅复制译文")
        expectClipboard((0..28).joinToString("\n") { "译文$it" })
    }

    @Test @Config(sdk=[34],qualifiers="w320dp-h640dp-port-mdpi")
    fun copyLiveCaptionsKeepsVisibleWordsDuringCorrection() {
        val app = ui.activity.application as App
        awaitText("新录音")
        val live = Live("copy-live", 5000, "实时转写", Slice(2000, 5000, "来週は"))
        runBlocking {
            app.dao.put(Caption(live.id, 0, 1900, "今週です。", "是这周。"))
        }
        app.current.value = live
        awaitText("今週です。")
        selectCaption("来週は")
        app.current.value = live.copy(time=7000, partial=Slice(2000, 7000, "来週は休み。"), zh="下周休息。")
        awaitText("来週は")
        ui.onNodeWithText("下周休息。").assertDoesNotExist()
        capture("caption-live-narrow")
        tap("复制")
        ui.onNodeWithText("仅复制译文").assertIsNotEnabled()
        ui.onNodeWithText("同时复制原文和译文").assertIsNotEnabled()
        capture("copy-popup-narrow")
        tap("仅复制原文")
        expectClipboard("来週は")
        awaitText("下周休息。")
        selectCaption("下周休息。")
        tap("全选")
        tap("复制")
        tap("同时复制原文和译文")
        expectClipboard("今週です。\n是这周。\n\n来週は休み。\n下周休息。")
        awaitText("下周休息。")
    }

    @Test fun summaryIsOptInAndLocalResultHasTimestamps() {
        val app=ui.activity.application as App
        awaitText("新录音")
        app.credentials.value=Credentials("fixture-only","","fixture")
        val item=Note("summary","金曜日の会議",100,"fixture",20000,"done")
        val line=Caption(item.id,7000,9500,"来週の金曜日です。","下周五。",true)
        runBlocking {
            app.dao.add(item)
            app.dao.put(line)
        }
        tap(item.title)
        awaitText("下周五。")
        capture("summary-entry")
        openRecordingMenu()
        tap("总结")
        awaitText("录音总结")
        awaitText(SUMMARY_MODEL)
        ui.onNodeWithText("生成总结").assertIsNotEnabled()
        capture("summary-confirm")
        val check=ui.onNodeWithText("我已确认此模型",substring=true)
        check.assertIsOff().performClick()
        ui.onNodeWithText("生成总结").assertIsEnabled()
        ui.onNodeWithText("English").performClick()
        check.assertIsOff()
        ui.onNodeWithText("生成总结").assertIsNotEnabled()
        tap("关闭")
        Assert.assertTrue(app.summaries.state.value.isEmpty())
        val source=summarySource(item.id,true,listOf(line))
        val result=SummaryText("下周五将举行产品讨论会。",
            listOf(SummaryPoint("团队确认了讨论时间，地点仍待确定。",7000L)),listOf("会前整理反馈。"))
        runBlocking {
            app.dao.saveSummary(RecordingSummary(item.id,true,"zh-CN",source.hash,SUMMARY_MODEL,result.encode()))
        }
        openRecordingMenu()
        tap("总结")
        awaitText(result.overview)
        ui.onNodeWithText("会前整理反馈。",substring=true).assertIsDisplayed()
        capture("summary-result")
        ui.onNode(hasText(clock(7000)) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        awaitGone("录音总结")
        openRecordingMenu()
        tap("总结")
        awaitText(result.overview)
        tap("重新生成")
        ui.onNodeWithText("生成总结").assertIsNotEnabled()
        tap("取消")
        awaitText(result.overview)
        tap("删除总结")
        tap("删除")
        awaitGone("录音总结")
        awaitText("下周五。")
    }

    @Test @Config(sdk=[34],qualifiers="w320dp-h640dp-port-mdpi")
    fun noAutomaticSummaryWithoutTextOrKey() {
        val app=ui.activity.application as App
        awaitText("新录音")
        val note=Note("empty-summary","保存的录音",10,"local",2000,"done")
        runBlocking { app.dao.add(note) }
        tap(note.title)
        awaitText("精校版")
        openRecordingMenu()
        capture("options-popup-narrow")
        tap("导出")
        ui.onNodeWithText("M4A").assertIsEnabled()
        for(label in listOf("TXT","Markdown","PDF","SRT")) ui.onNodeWithText(label).assertIsNotEnabled()
        capture("options-popup-empty")
        tap("导出")
        tap("总结")
        awaitText("还没有可总结的原文。转写完成后再试。")
        ui.onNodeWithText("生成总结").assertDoesNotExist()
        tap("关闭")
        runBlocking { app.dao.put(Caption(note.id,0,1500,"例文","例句",true)) }
        awaitText("例句")
        openRecordingMenu()
        tap("总结")
        awaitText("管理 API Key")
        ui.onNodeWithText("生成总结").assertDoesNotExist()
        tap("关闭")
        app.credentials.value=Credentials("fixture-secret","","local")
        openRecordingMenu()
        tap("总结")
        awaitText(SUMMARY_MODEL)
        capture("summary-narrow")
        ui.onNodeWithText("生成总结").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        tap("关闭")
        Assert.assertTrue(app.summaries.state.value.isEmpty())
    }

    @Test fun launcherHasFullBleedAdaptiveBackground() {
        val icon=ui.activity.applicationInfo.loadIcon(ui.activity.packageManager)
        Assert.assertTrue(icon is android.graphics.drawable.AdaptiveIconDrawable)
        val bg=(icon as android.graphics.drawable.AdaptiveIconDrawable).background
        Assert.assertEquals(0xff884028.toInt(),(bg as android.graphics.drawable.ColorDrawable).color)
        val out=File("build/screens/launcher.png")
        out.parentFile!!.mkdirs()
        val image=Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888)
        icon.setBounds(0,0,240,240)
        icon.draw(Canvas(image))
        out.outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
        image.recycle()
    }
}
