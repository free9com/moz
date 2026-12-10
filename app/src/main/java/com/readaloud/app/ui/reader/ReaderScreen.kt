package com.readaloud.app.ui.reader

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.readaloud.app.AppContainer
import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.playback.PlaybackStatus
import com.readaloud.app.settings.AppSettings
import com.readaloud.app.ui.listen.ListenPanel
import com.readaloud.app.ui.listen.ListenViewModel
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** 当前朗读段落的底色，比页面背景明显更深。 */
private val PlayingParagraphBackground = Color(0xFFC9B495)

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
    var showListenPanel by remember { mutableStateOf(false) }
    /** -1 表示续上上次落点；>=0 表示从该段开始朗读。 */
    var listenStartSeq by remember { mutableIntStateOf(-1) }
    var longPressedParagraph by remember { mutableStateOf<Int?>(null) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val savedSeq = ReaderNavigation.paragraphSeqForChapter(progress?.paragraphSeq)
    val currentSeq = ReaderNavigation.resolveParagraphSeq(savedSeq, paragraphs.size)
    val bookmarked = bookmarks.any { it.chapterSeq == chapterSeq && it.paragraphSeq == currentSeq }

    val playState by listenVm.playerState.collectAsStateWithLifecycle()
    val playingSeq = if (showListenPanel &&
        playState.bookId == bookId &&
        playState.chapterSeq == chapterSeq &&
        playState.chapterId != null &&
        playState.status != PlaybackStatus.IDLE
    ) playState.currentParagraphSeq else -1

    LaunchedEffect(playingSeq) {
        if (playingSeq < 0 || paragraphs.isEmpty()) return@LaunchedEffect
        val target = playingSeq.coerceIn(0, paragraphs.lastIndex)
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
            listState.animateScrollToItem(target)
        }
    }

    fun openListen(startSeq: Int) {
        listenStartSeq = startSeq
        showListenPanel = true
    }

    fun exitListen() {
        listenVm.saveExitPoint()
        showListenPanel = false
        listenStartSeq = -1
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
    LaunchedEffect(showListenPanel, listenChapter, listenStartSeq) {
        if (!showListenPanel || listenChapter == null) return@LaunchedEffect
        val seq = listenStartSeq
        listenStartSeq = -1
        if (seq >= 0) listenVm.startAt(seq) else listenVm.ensureStarted()
    }

    var restoredChapter by remember { mutableStateOf(-1) }
    LaunchedEffect(chapterSeq, paragraphs.size) {
        if (paragraphs.isEmpty() || restoredChapter == chapterSeq) return@LaunchedEffect
        val saved = vm.initialParagraphSeq()
        listState.scrollToItem(ReaderNavigation.resolveParagraphSeq(saved, paragraphs.size))
        restoredChapter = chapterSeq
    }

    // 阅读过程中持续记录落点：退出、切章、切到听书都能从这里续上。
    LaunchedEffect(chapterSeq, paragraphs.size) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                val seq = index.coerceIn(0, (paragraphs.size - 1).coerceAtLeast(0))
                vm.savePosition(seq)
            }
    }

    fun movePage(previous: Boolean) {
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val target = if (previous) {
            ReaderNavigation.previousPage(
                visibleFirstIndex = visibleItems.firstOrNull()?.index ?: 0,
                paragraphCount = paragraphs.size,
            )
        } else {
            ReaderNavigation.nextPage(
                visibleLastIndex = visibleItems.lastOrNull()?.index ?: 0,
                paragraphCount = paragraphs.size,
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
        coroutineScope.launch { listState.animateScrollToItem(resolved) }
    }

    val handlePageTap by rememberUpdatedState { y: Float, height: Int ->
        if (y < height / 2f) movePage(previous = true) else movePage(previous = false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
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
            if (showListenPanel) {
                ListenPanel(vm = listenVm)
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onLongPress = { offset ->
                            longPressedParagraph = listState.layoutInfo.visibleItemsInfo
                                .firstOrNull { info ->
                                    offset.y >= info.offset && offset.y < info.offset + info.size
                                }?.index
                        },
                        onTap = { offset ->
                            // 菜单展开时，先点是关闭菜单，不翻页。
                            if (longPressedParagraph != null) {
                                longPressedParagraph = null
                            } else {
                                handlePageTap(offset.y, size.height)
                            }
                        },
                    )
                }
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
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
                    Box {
                        Text(
                            text = paragraph.text,
                            style = bodyStyle,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    color = if (index == playingSeq) PlayingParagraphBackground
                                    else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                        DropdownMenu(
                            expanded = longPressedParagraph == index,
                            onDismissRequest = { longPressedParagraph = null },
                        ) {
                            DropdownMenuItem(
                                text = { Text("朗读") },
                                onClick = {
                                    longPressedParagraph = null
                                    vm.savePosition(index)
                                    vm.saveExitPoint(index)
                                    openListen(index)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("复制") },
                                onClick = {
                                    longPressedParagraph = null
                                    clipboardManager.setText(AnnotatedString(paragraph.text))
                                    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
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
