package ai.secondsense.app.dashboard

/**
 * Recent pipeline events for the admin dashboard timeline: what the app SAID, what it BEEPED,
 * hazard and context changes. A fixed-size ring, newest last. Every call is synchronized,
 * because the UI thread and the frame thread both write here.
 */
class EventLog(private val capacity: Int = 40) {

    data class Event(val atMs: Long, val kind: String, val text: String)

    private val items = ArrayDeque<Event>()

    @Synchronized
    fun add(kind: String, text: String, nowMs: Long) {
        items.addLast(Event(nowMs, kind, text))
        while (items.size > capacity) items.removeFirst()
    }

    /** Newest first. */
    @Synchronized
    fun newestFirst(): List<Event> = items.reversed()
}
