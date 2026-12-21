package com.neo.novastream.ui

import com.neo.novastream.data.StreamItem

/**
 * Metadata feature ViewModel state (audit ViewModel-extraction
 * batch): the dwell episode-prefetch queue extracted from
 * AppViewModel. Series cards that stay on screen enqueue here;
 * workers fetch newest-screenful first, queue capped with the
 * oldest (scrolled-past) dropped. Press/open bypasses the queue.
 */
class MetadataViewModel(
    private val keyOf: (StreamItem) -> String,
    private val capacity: Int = 30,
    private val maxWorkers: Int = 2,
) {
    private val queue = ArrayDeque<StreamItem>()
    private val queuedKeys = mutableSetOf<String>()
    private var workers = 0

    /**
     * Enqueue [item]; returns true when the caller should start a
     * worker. Duplicate/in-flight keys are rejected by the caller
     * via [alreadyInFlight].
     */
    fun enqueue(item: StreamItem, alreadyInFlight: Boolean): Boolean {
        val key = keyOf(item)
        synchronized(queue) {
            if (key in queuedKeys || alreadyInFlight) return false
            while (queue.size >= capacity) {
                val dropped = queue.removeFirst()
                queuedKeys.remove(keyOf(dropped))
            }
            queue.addLast(item)
            queuedKeys += key
            if (workers < maxWorkers) {
                workers++
                return true
            }
            return false
        }
    }

    /** Next item for a worker (newest first), null = worker exits. */
    fun poll(): StreamItem? = synchronized(queue) {
        val next = queue.removeLastOrNull()
        if (next == null) {
            workers--
        } else {
            queuedKeys.remove(keyOf(next))
        }
        next
    }

    fun queuedCount(): Int = synchronized(queue) { queue.size }
}
