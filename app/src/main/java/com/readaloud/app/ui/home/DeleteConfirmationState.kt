package com.readaloud.app.ui.home

/** 书架删除确认的不可变状态。 */
data class DeleteConfirmationState(
    val pendingBookId: String? = null,
) {
    fun request(bookId: String): DeleteConfirmationState = copy(pendingBookId = bookId)

    fun cancel(): DeleteConfirmationState = copy(pendingBookId = null)

    /** 返回清理后的状态和待删除 id；再次调用不会重复删除。 */
    fun consume(): Pair<DeleteConfirmationState, String?> {
        val bookId = pendingBookId ?: return this to null
        return copy(pendingBookId = null) to bookId
    }
}
