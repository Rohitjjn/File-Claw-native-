package com.example.core.video

/**
 * Pure-Kotlin mutation operations for the video playlist queue (Play next, Add to end, Remove).
 * Guarantees current-item continuity whenever possible.
 */
object VideoQueueMutationPolicy {

    data class MutationResult(
        val items: List<VideoQueueItem>,
        val currentIndex: Int,
        val shouldReloadCurrent: Boolean = false,
        val shouldExitPlayer: Boolean = false
    )

    fun playNext(
        queue: List<VideoQueueItem>,
        currentIndex: Int,
        targetId: String
    ): MutationResult {
        if (queue.isEmpty() || currentIndex !in queue.indices) {
            return MutationResult(queue, currentIndex)
        }
        val targetIdx = queue.indexOfFirst { it.id == targetId }
        if (targetIdx < 0 || targetIdx == currentIndex) {
            return MutationResult(queue, currentIndex)
        }
        val currentId = queue[currentIndex].id
        val mutable = queue.toMutableList()
        val moving = mutable.removeAt(targetIdx)
        val newCurrentIdx = mutable.indexOfFirst { it.id == currentId }
        val insertIdx = (newCurrentIdx + 1).coerceIn(0, mutable.size)
        mutable.add(insertIdx, moving)
        return MutationResult(
            items = mutable,
            currentIndex = newCurrentIdx,
            shouldReloadCurrent = false,
            shouldExitPlayer = false
        )
    }

    fun addToQueueEnd(
        queue: List<VideoQueueItem>,
        currentIndex: Int,
        targetId: String
    ): MutationResult {
        if (queue.isEmpty() || currentIndex !in queue.indices) {
            return MutationResult(queue, currentIndex)
        }
        val targetIdx = queue.indexOfFirst { it.id == targetId }
        if (targetIdx < 0 || targetIdx == currentIndex || targetIdx == queue.lastIndex) {
            return MutationResult(queue, currentIndex)
        }
        val currentId = queue[currentIndex].id
        val mutable = queue.toMutableList()
        val moving = mutable.removeAt(targetIdx)
        mutable.add(moving)
        val newCurrentIdx = mutable.indexOfFirst { it.id == currentId }
        return MutationResult(
            items = mutable,
            currentIndex = newCurrentIdx,
            shouldReloadCurrent = false,
            shouldExitPlayer = false
        )
    }

    fun removeItem(
        queue: List<VideoQueueItem>,
        currentIndex: Int,
        targetId: String
    ): MutationResult {
        val targetIdx = queue.indexOfFirst { it.id == targetId }
        if (targetIdx < 0) return MutationResult(queue, currentIndex)

        val mutable = queue.toMutableList()
        mutable.removeAt(targetIdx)
        if (mutable.isEmpty()) {
            return MutationResult(
                items = emptyList(),
                currentIndex = 0,
                shouldReloadCurrent = false,
                shouldExitPlayer = true
            )
        }
        return when {
            targetIdx < currentIndex -> MutationResult(
                items = mutable,
                currentIndex = (currentIndex - 1).coerceIn(0, mutable.lastIndex),
                shouldReloadCurrent = false,
                shouldExitPlayer = false
            )
            targetIdx == currentIndex -> MutationResult(
                items = mutable,
                currentIndex = targetIdx.coerceIn(0, mutable.lastIndex),
                shouldReloadCurrent = true,
                shouldExitPlayer = true
            )
            else -> MutationResult(
                items = mutable,
                currentIndex = currentIndex.coerceIn(0, mutable.lastIndex),
                shouldReloadCurrent = false,
                shouldExitPlayer = false
            )
        }
    }
}
