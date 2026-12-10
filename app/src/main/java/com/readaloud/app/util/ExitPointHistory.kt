package com.readaloud.app.util

import com.readaloud.app.data.db.ExitPointEntity

/** 退出点按每本书各自保留最近 3 个的纯计算逻辑。 */
object ExitPointHistory {

    const val LIMIT = 3

    /** 返回需要淘汰的旧退出点：逐本独立淘汰，互不影响。 */
    fun prune(points: List<ExitPointEntity>): List<ExitPointEntity> =
        points.groupBy { it.bookId }.values.flatMap { bookPoints ->
            bookPoints.sortedByDescending { it.updatedAt }.drop(LIMIT)
        }
}
