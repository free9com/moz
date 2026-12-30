package com.readaloud.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.readaloud.app.AppContainer
import com.readaloud.app.ui.dict.DictionaryScreen
import com.readaloud.app.ui.home.HomeScreen
import com.readaloud.app.ui.reader.ReaderScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

@Composable
fun AppNavHost(
    container: AppContainer,
    openedBookId: StateFlow<String?>,
    openPlaybackTick: StateFlow<Int>,
) {
    val navController = rememberNavController()
    val incomingBookId by openedBookId.collectAsStateWithLifecycle()
    val playbackTick by openPlaybackTick.collectAsStateWithLifecycle()

    LaunchedEffect(incomingBookId) {
        val bookId = incomingBookId ?: return@LaunchedEffect
        val chapterSeq = withContext(Dispatchers.IO) {
            container.positionRepository.get(container.readerId, bookId)?.chapterSeq ?: 0
        }
        navController.navigate("reader/$bookId/$chapterSeq") {
            launchSingleTop = true
        }
    }

    // 点通知回到应用时，直接落在播放器当前章节/段落，并同步存档，
    // 避免阅读页的恢复落点与息屏听书落点不一致（TXT 与 EPUB 同路径）。
    LaunchedEffect(playbackTick) {
        if (playbackTick == 0) return@LaunchedEffect
        val state = container.player.state.value
        val bookId = state.bookId ?: return@LaunchedEffect
        val chapterSeq = state.chapterSeq
        if (chapterSeq < 0) return@LaunchedEffect
        val paragraphSeq = state.currentParagraphSeq.coerceAtLeast(0)
        withContext(Dispatchers.IO) {
            container.positionRepository.save(container.readerId, bookId, chapterSeq, paragraphSeq)
            container.chapterProgressRepository.save(
                container.readerId,
                bookId,
                chapterSeq,
                paragraphSeq,
            )
        }
        navController.navigate("reader/$bookId/$chapterSeq") {
            launchSingleTop = true
        }
    }

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(container) { book, chapterSeq ->
                navController.navigate("reader/${book.id}/$chapterSeq")
            }
        }

        composable(
            route = "reader/{bookId}/{chapterSeq}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("chapterSeq") { type = NavType.IntType },
            ),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId") ?: ""
            val chapterSeq = entry.arguments?.getInt("chapterSeq") ?: 0
            ReaderScreen(
                container = container,
                bookId = bookId,
                chapterSeq = chapterSeq,
                onBack = { navController.popBackStack() },
                onDictionary = { navController.navigate("dict/$bookId") },
                onSelectChapter = { seq ->
                    navController.navigate("reader/$bookId/$seq") {
                        popUpTo("reader/$bookId/$chapterSeq") { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = "dict/{bookId}",
            arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId") ?: ""
            DictionaryScreen(
                container = container,
                bookId = bookId,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
