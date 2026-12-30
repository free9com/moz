package com.readaloud.app.ui.reader

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.readaloud.app.AppContainer
import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.settings.AppSettings
import com.readaloud.app.ui.listen.ListenPanel
import com.readaloud.app.ui.listen.ListenViewModel
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/** 当前朗读段落的底色，比页面背景明显更深。 */
private val PlayingParagraphBackground = Color(0xFFC9B495)

private data class SelectionMenu(
    val rect: Rect,
    val onCopy: (() -> Unit)?,
    val onSelectAll: (() -> Unit)?,
)

/**
 * 把选择菜单放在选中文字上方：横向与选区左端对齐，纵向留出 gap。
 * 上方空间不足（选区贴着屏幕顶）时退到选区下方，并始终限制在窗口内。
 * 抽成纯函数便于单测，不依赖 Compose 布局。
 */
internal fun selectionMenuOffset(
    selection: Rect,
    windowSize: IntSize,
    popupSize: IntSize,
    gapPx: Int,
): IntOffset {
    val maxX = (windowSize.width - popupSize.width).coerceAtLeast(0)
    val maxY = (windowSize.height - popupSize.height).coerceAtLeast(0)
    val x = selection.left.roundToInt().coerceIn(0, maxX)
    val above = selection.top.roundToInt() - gapPx - popupSize.height
    val y = if (above >= 0) above else selection.bottom.roundToInt() + gapPx
    return IntOffset(x, y.coerceIn(0, maxY))
}

/** 用自定义工具栏替换系统选择菜单，以便加入“朗读”。 */
private class ReaderSelectionToolbar(
    private val onShow: (SelectionMenu) -> Unit,
    private val onHide: () -> Unit,
    private val onAction: () -> Unit,
) : TextToolbar {
    private var shown = false

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        shown = true
        onShow(SelectionMenu(rect, onCopyRequested, onSelectAllRequested))
    }

    override fun hide() {
        // 即使菜单是点击“朗读/复制”后主动收起的，选择真正释放时也必须复位抑制标志，
        // 否则下一次长按不会再弹出菜单。
        shown = false
        onHide()
    }

    /** 点了菜单项后先收起菜单，等选择真正释放时再由 hide() 复位。 */
    fun hideAfterAction() {
        shown = false
        onAction()
    }

    override val status: TextToolbarStatus
        get() = if (shown) TextToolbarStatus.Shown else TextToolbarStatus.Hidden
}

/**
 * 正文默认不可选；用 SelectionContainer 包住 Text 才能长按选中。
 * 每段单独提供 TextToolbar，这样菜单能带上“朗读”；起播位置取选择手势在正文内的字符偏移，
 * 不依赖系统菜单坐标，避免坐标换算误差导致从头播放。
 */
@Composable
internal fun SelectableParagraphText(
    text: String,
    style: TextStyle,
    color: Color,
    onReadAloud: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var selectionStart by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<SelectionMenu?>(null) }
    var suppressMenu by remember { mutableStateOf(false) }
    // 重建 SelectionContainer 才能清掉长按留下的选中高亮；每次关闭菜单时自增。
    var selectionResetKey by remember { mutableIntStateOf(0) }
    val toolbar = remember {
        ReaderSelectionToolbar(
            onShow = { if (!suppressMenu) menu = it },
            onHide = {
                suppressMenu = false
                menu = null
            },
            onAction = {
                suppressMenu = true
                menu = null
            },
        )
    }
    CompositionLocalProvider(LocalTextToolbar provides toolbar) {
        key(selectionResetKey) {
            SelectionContainer(modifier = modifier) {
                Text(
                    text = text,
                    style = style,
                    color = color,
                    onTextLayout = { textLayout = it },
                    modifier = Modifier.pointerInput(text) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downOffset = textLayout?.getOffsetForPosition(down.position) ?: 0
                            val up = waitForUpOrCancellation()
                            val upOffset = up?.let { textLayout?.getOffsetForPosition(it.position) }
                            selectionStart = minOf(downOffset, upOffset ?: downOffset)
                                .coerceIn(0, text.length)
                        }
                    },
                )
            }
        }
    }

    menu?.let { activeMenu ->
        val startOffset = selectionStart
        // 菜单横排贴在选中文字上方，不遮挡正文。
        val gapPx = with(LocalDensity.current) { 8.dp.toPx().roundToInt() }
        val positionProvider = remember(activeMenu.rect, gapPx) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset = selectionMenuOffset(
                    selection = activeMenu.rect,
                    windowSize = windowSize,
                    popupSize = popupContentSize,
                    gapPx = gapPx,
                )
            }
        }
        Popup(
            popupPositionProvider = positionProvider,
            properties = PopupProperties(focusable = true),
            onDismissRequest = {
                toolbar.hide()
                // 点击弹框外部时一并清掉正文里的选中区域。
                selectionResetKey++
            },
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactMenuRow("朗读") {
                        toolbar.hideAfterAction()
                        onReadAloud(startOffset)
                    }
                    activeMenu.onCopy?.let { copy ->
                        CompactMenuRow("复制") {
                            toolbar.hideAfterAction()
                            copy()
                        }
                    }
                    activeMenu.onSelectAll?.let { selectAll ->
                        CompactMenuRow("全选") {
                            toolbar.hideAfterAction()
                            selectAll()
                        }
                    }
                }
            }
        }
    }
}

/** 菜单项只有两三个字，用紧凑的 clickable Text 代替默认有 48dp 最低高度的菜单项。 */
@Composable
private fun CompactMenuRow(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/**
 * 阅读页的点击翻页：不消费 down，避免抢走正文的长按选择手势；只在确认是短按时消费 up。
 */
internal fun Modifier.readerPageTap(onTap: (Offset, Int) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                waitForUpOrCancellation()
            }
            if (up != null) {
                up.consume()
                onTap(up.position, size.height)
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    container: AppContainer,
    bookId: String,
    chapterSeq: Int,
    onBack: () -> Unit,
    onDictionary: () -> Unit,
    onSelectChapter: (Int) -> Unit,
) {
    val vm: ReaderViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ReaderViewModel(container, bookId, chapterSeq) }
        }
    )
    val listenVm: ListenViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ListenViewModel(container, bookId, chapterSeq) }
        }
    )
    val chapter by vm.chapter.collectAsStateWithLifecycle()
    val paragraphs by vm.paragraphs.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val exitPoints by vm.exitPoints.collectAsStateWithLifecycle()
    val chapters by vm.chapters.collectAsStateWithLifecycle()
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = AppSettings(),
    )
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = settings.fontSizeSp.sp,
        lineHeight = settings.lineHeightSp.sp,
    )

    var showToc by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showTextSettings by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    /** 正文默认全屏；点屏幕中段才唤出顶部菜单栏与底部朗读栏。 */
    var chromeVisible by remember { mutableStateOf(false) }
    var showListenPanel by remember { mutableStateOf(false) }
    /** -1 表示续上上次落点；>=0 表示从该段开始朗读。 */
    var listenStartSeq by remember { mutableIntStateOf(-1) }
    /** 从选中文字起播时，记录选中处在该段内的字符偏移。 */
    var listenStartOffset by remember { mutableIntStateOf(0) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val savedSeq = ReaderNavigation.paragraphSeqForChapter(progress?.paragraphSeq)
    val currentSeq = ReaderNavigation.resolveParagraphSeq(savedSeq, paragraphs.size)
    val bookmarked = bookmarks.any { it.chapterSeq == chapterSeq && it.paragraphSeq == currentSeq }

    val playState by listenVm.playerState.collectAsStateWithLifecycle()
    // 高亮/跟随只看播放器真实落点，与朗读栏是否唤出无关。
    val playbackTarget = ReaderNavigation.activePlaybackTarget(playState, bookId)
    val playingSeq = if (playbackTarget?.chapterSeq == chapterSeq) {
        playbackTarget.paragraphSeq
    } else {
        -1
    }

    // 关屏朗读时 collectAsStateWithLifecycle 会停更；亮屏后直接从 StateFlow 取最新落点，
    // 确保显示的是当前正在朗读的页面，而不是进页时恢复的旧位置。
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentChapterSeq by rememberUpdatedState(chapterSeq)
    val currentOnSelectChapter by rememberUpdatedState(onSelectChapter)
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_RESUME) resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 亮屏朗读时实时跟随：同章滚动到正在读的段落，跨章切到朗读章节，
    // 保证不熄屏也能一直看到正在朗读的文字（TXT / EPUB 共用同一逻辑）。
    LaunchedEffect(playbackTarget) {
        val target = playbackTarget ?: return@LaunchedEffect
        if (target.chapterSeq != currentChapterSeq) {
            vm.savePositionAt(target.chapterSeq, target.paragraphSeq)
            currentOnSelectChapter(target.chapterSeq)
        } else if (paragraphs.isNotEmpty()) {
            val seq = target.paragraphSeq.coerceIn(0, paragraphs.lastIndex)
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == seq }) {
                listState.animateScrollToItem(seq)
            }
        }
    }

    LaunchedEffect(resumeTick) {
        if (resumeTick == 0) return@LaunchedEffect
        val saved = container.positionRepository.get(container.readerId, bookId)
        val target = ReaderNavigation.resumePlaybackTarget(
            state = listenVm.playerState.value,
            bookId = bookId,
            savedChapterSeq = saved?.chapterSeq,
            savedParagraphSeq = saved?.paragraphSeq,
        ) ?: return@LaunchedEffect
        if (target.chapterSeq != currentChapterSeq) {
            vm.savePositionAt(target.chapterSeq, target.paragraphSeq)
            currentOnSelectChapter(target.chapterSeq)
        } else if (paragraphs.isNotEmpty()) {
            listState.scrollToItem(target.paragraphSeq.coerceIn(0, paragraphs.lastIndex))
        }
    }

    fun openListen(startSeq: Int, charOffset: Int = 0) {
        listenStartSeq = startSeq
        listenStartOffset = charOffset.coerceAtLeast(0)
        showListenPanel = true
    }

    fun exitListen() {
        listenVm.saveExitPoint()
        showListenPanel = false
        listenStartSeq = -1
        listenStartOffset = 0
    }

    BackHandler(enabled = !showToc && !showBookmarks && !showTextSettings && !showOverflowMenu) {
        if (showListenPanel) {
            exitListen()
        } else {
            vm.saveExitPoint(currentSeq)
            onBack()
        }
    }

    val listenChapter by listenVm.chapter.collectAsStateWithLifecycle()
    LaunchedEffect(showListenPanel, listenChapter, listenStartSeq, listenStartOffset) {
        if (!showListenPanel || listenChapter == null) return@LaunchedEffect
        val seq = listenStartSeq
        val offset = listenStartOffset
        listenStartSeq = -1
        listenStartOffset = 0
        if (seq >= 0) listenVm.startAt(seq, offset) else listenVm.ensureStarted()
    }

    var restoredChapter by remember { mutableIntStateOf(-1) }
    LaunchedEffect(chapterSeq, paragraphs.size) {
        if (paragraphs.isEmpty() || restoredChapter == chapterSeq) return@LaunchedEffect
        // 若本章正在朗读，先落在正在读的段落，而不是旧存档点。
        val live = ReaderNavigation.activePlaybackTarget(listenVm.playerState.value, bookId)
            ?.takeIf { it.chapterSeq == chapterSeq }
        val target = ReaderNavigation.restoreParagraphSeq(
            live = live,
            savedParagraphSeq = if (live == null) vm.initialParagraphSeq() else null,
            paragraphCount = paragraphs.size,
        )
        listState.scrollToItem(target)
        restoredChapter = chapterSeq
    }

    // 恢复完成前禁止回写滚动落点：进入章节时 firstVisibleItemIndex 还是 0，
    // 提前回写会把已保存位置（含息屏听书的落点）覆盖成章首。
    LaunchedEffect(chapterSeq, paragraphs.size, restoredChapter) {
        if (restoredChapter != chapterSeq || paragraphs.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                val seq = index.coerceIn(0, paragraphs.lastIndex)
                vm.savePosition(seq)
            }
    }

    fun movePage(previous: Boolean) {
        val layoutInfo = listState.layoutInfo
        val visibleItems = ReaderNavigation.bodyVisibleItems(
            layoutInfo.visibleItemsInfo.map {
                ReaderNavigation.VisibleItem(it.index, it.offset, it.size)
            },
            paragraphs.size,
        )
        val lastVisible = visibleItems.lastOrNull()
        // 段尾超过可视区底部即「文字没显示全」，翻页后要先把它完整显示出来。
        val lastClipped = ReaderNavigation.isClipped(lastVisible, layoutInfo.viewportEndOffset)
        val target = if (previous) {
            ReaderNavigation.previousPage(
                visibleFirstIndex = visibleItems.firstOrNull()?.index ?: 0,
                paragraphCount = paragraphs.size,
            )
        } else {
            ReaderNavigation.nextPage(
                visibleLastIndex = lastVisible?.index ?: 0,
                paragraphCount = paragraphs.size,
                lastClipped = lastClipped,
            )
        }

        if (target.chapterDelta != 0) {
            val nextSeq = chapterSeq + target.chapterDelta
            if (chapters.any { it.seq == nextSeq }) {
                vm.savePositionAt(nextSeq, target.paragraphSeq)
                onSelectChapter(nextSeq)
            }
            return
        }

        val resolved = ReaderNavigation.resolveParagraphSeq(target.paragraphSeq, paragraphs.size)
        vm.savePosition(resolved)
        val viewportHeight = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
        // 单段比整屏还长时对齐段首会反复停在同一段，改为按整屏像素推进，保证章节持续往下读。
        val scrollByScreen = lastVisible?.let { last ->
            !previous && lastClipped && resolved == last.index && last.size > viewportHeight
        } ?: false
        coroutineScope.launch {
            if (scrollByScreen) {
                listState.animateScrollBy(viewportHeight.toFloat())
            } else {
                listState.animateScrollToItem(resolved)
            }
        }
    }

    val handlePageTap by rememberUpdatedState { y: Float, height: Int ->
        when (ReaderNavigation.tapZone(y, height)) {
            ReaderNavigation.TapZone.PREVIOUS_PAGE -> movePage(previous = true)
            ReaderNavigation.TapZone.MENU -> chromeVisible = !chromeVisible
            ReaderNavigation.TapZone.NEXT_PAGE -> movePage(previous = false)
        }
    }

    Scaffold(
        topBar = {
            if (chromeVisible) TopAppBar(
                title = {
                    Text(
                        chapter?.title ?: "阅读",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        vm.saveExitPoint(currentSeq)
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showToc = true }) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = "目录")
                    }
                    IconButton(
                        onClick = {
                            if (showListenPanel) exitListen() else openListen(-1)
                        },
                    ) {
                        if (showListenPanel) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = "退出朗读")
                        } else {
                            Icon(Icons.Filled.Headset, contentDescription = "朗读")
                        }
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (bookmarked) "取消书签" else "收藏当前段落") },
                                leadingIcon = {
                                    Icon(
                                        if (bookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    val excerpt = paragraphs.getOrNull(currentSeq)?.text.orEmpty()
                                    vm.toggleBookmark(currentSeq, excerpt)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("朗读当前段落") },
                                leadingIcon = {
                                    Icon(Icons.Filled.Headset, contentDescription = null)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    vm.savePosition(currentSeq)
                                    vm.saveExitPoint(currentSeq)
                                    openListen(currentSeq)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("复制当前段落") },
                                leadingIcon = {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    clipboardManager.setText(
                                        AnnotatedString(paragraphs.getOrNull(currentSeq)?.text.orEmpty()),
                                    )
                                    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("书签列表") },
                                leadingIcon = { Icon(Icons.Filled.Bookmarks, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showBookmarks = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("字体与行距") },
                                leadingIcon = { Icon(Icons.Filled.FormatSize, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showTextSettings = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("发音词典") },
                                leadingIcon = { Icon(Icons.Filled.Translate, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    vm.saveExitPoint(currentSeq)
                                    onDictionary()
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            // 中段唤出菜单时同时显示底部朗读栏；朗读开始后也保持可见，方便控制。
            if (chromeVisible) {
                ListenPanel(vm = listenVm)
            }
        },
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .readerPageTap { offset, height -> handlePageTap(offset.y, height) }
        ) {
            // 章末留白至少占一屏：这样最后几段也能被滚动对齐到页首，
            // 章节末尾只显示本章剩余正文 + 空白，不会把上一页内容再带出来。
            val chapterEndSpace = maxHeight
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // 页边距比原来的 16.dp 减半。
                contentPadding = PaddingValues(8.dp),
            ) {
                itemsIndexed(paragraphs, key = { _, p -> p.id }) { index, paragraph ->
                    // 章标题紧跟第一段正文，不单独占一屏。
                    if (index == 0) {
                        chapter?.title?.takeIf { it.isNotBlank() }?.let { title ->
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                    }
                    SelectableParagraphText(
                        text = paragraph.text,
                        style = bodyStyle,
                        color = MaterialTheme.colorScheme.onBackground,
                        onReadAloud = { offset ->
                            vm.savePosition(index)
                            vm.saveExitPoint(index)
                            openListen(index, offset)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = if (index == playingSeq) PlayingParagraphBackground
                                else Color.Transparent,
                                shape = RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 5.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                }
                if (paragraphs.isNotEmpty()) {
                    item(key = "chapter-end-space") {
                        Spacer(Modifier.fillMaxWidth().height(chapterEndSpace))
                    }
                }
            }
        }
    }

    if (showBookmarks) {
        ModalBottomSheet(onDismissRequest = { showBookmarks = false }) {
            Text(
                text = "书签与退出点",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            LazyColumn {
                if (exitPoints.isNotEmpty()) {
                    item {
                        Text(
                            text = "最近退出点（每本最多 3 个）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    items(exitPoints, key = { "exit-${it.id}" }) { point ->
                        val title = chapters.firstOrNull { it.seq == point.chapterSeq }?.title
                            ?: "第 ${point.chapterSeq + 1} 章"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showBookmarks = false
                                    vm.savePositionAt(point.chapterSeq, point.paragraphSeq)
                                    if (point.chapterSeq != chapterSeq) {
                                        onSelectChapter(point.chapterSeq)
                                    } else if (paragraphs.isNotEmpty()) {
                                        coroutineScope.launch {
                                            listState.animateScrollToItem(
                                                point.paragraphSeq.coerceIn(0, paragraphs.lastIndex),
                                            )
                                        }
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "第 ${point.paragraphSeq + 1} 段",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { vm.removeExitPoint(point.id) }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "删除退出点")
                            }
                        }
                    }
                }
                item {
                    Text(
                        text = "我的书签",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                if (bookmarks.isEmpty()) {
                    item {
                        Text(
                            text = "还没有书签。点击顶部书签图标收藏当前段落。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                }
                items(bookmarks, key = { it.id }) { bookmark ->
                    val title = chapters.firstOrNull { it.seq == bookmark.chapterSeq }?.title
                        ?: "第 ${bookmark.chapterSeq + 1} 章"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showBookmarks = false
                                vm.savePositionAt(bookmark.chapterSeq, bookmark.paragraphSeq)
                                if (bookmark.chapterSeq != chapterSeq) {
                                    onSelectChapter(bookmark.chapterSeq)
                                } else if (paragraphs.isNotEmpty()) {
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(
                                            bookmark.paragraphSeq.coerceIn(0, paragraphs.lastIndex),
                                        )
                                    }
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = bookmark.excerpt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { vm.removeBookmark(bookmark.id) }) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "删除书签")
                        }
                    }
                }
            }
        }
    }

    if (showToc) {
        ModalBottomSheet(onDismissRequest = { showToc = false }) {
            TocSheet(
                chapters = chapters,
                currentChapterSeq = chapterSeq,
                onSelect = { seq ->
                    showToc = false
                    if (seq != chapterSeq) onSelectChapter(seq)
                },
            )
        }
    }

    if (showTextSettings) {
        ModalBottomSheet(onDismissRequest = { showTextSettings = false }) {
            TextSettingsSheet(
                fontSizeSp = settings.fontSizeSp,
                lineHeightSp = settings.lineHeightSp,
                onFontSize = { value ->
                    coroutineScope.launch {
                        container.settingsRepository.setFontSizeSp(value)
                    }
                },
                onLineHeight = { value ->
                    coroutineScope.launch {
                        container.settingsRepository.setLineHeightSp(value)
                    }
                },
            )
        }
    }
}

@Composable
private fun TocSheet(
    chapters: List<ChapterMeta>,
    currentChapterSeq: Int,
    onSelect: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    val anchorIndex = ReaderNavigation.tocAnchorIndex(chapters, currentChapterSeq)

    // 打开目录即定位到当前章，避免长目录里手动翻找。
    LaunchedEffect(anchorIndex, chapters.size) {
        if (chapters.isNotEmpty()) {
            listState.scrollToItem(anchorIndex)
        }
    }

    Text(
        text = "目录",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
    LazyColumn(state = listState) {
        items(chapters, key = { it.seq }) { item ->
            val selected = item.seq == currentChapterSeq
            Text(
                text = "${item.seq + 1}. ${item.title}",
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(item.seq) }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun TextSettingsSheet(
    fontSizeSp: Float,
    lineHeightSp: Float,
    onFontSize: (Float) -> Unit,
    onLineHeight: (Float) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text("字体与行距", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        StepRow(
            label = "字号",
            value = "${fontSizeSp.toInt()}sp",
            canDecrease = fontSizeSp > 14f,
            canIncrease = fontSizeSp < 32f,
            onDecrease = { onFontSize(fontSizeSp - 1f) },
            onIncrease = { onFontSize(fontSizeSp + 1f) },
        )
        StepRow(
            label = "行距",
            value = "${lineHeightSp.toInt()}sp",
            canDecrease = lineHeightSp > 18f,
            canIncrease = lineHeightSp < 48f,
            onDecrease = { onLineHeight(lineHeightSp - 2f) },
            onIncrease = { onLineHeight(lineHeightSp + 2f) },
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun StepRow(
    label: String,
    value: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDecrease, enabled = canDecrease) { Text("-") }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        TextButton(onClick = onIncrease, enabled = canIncrease) { Text("+") }
    }
}
