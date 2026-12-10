package dev.kalane.maganghub

/** One snapshot+apply at a time; never hold SESSION_LOCK across network I/O. */
object ReviewMonitorGate {
    private val lock = Any()
    fun run(block: () -> Unit) = synchronized(lock) { block() }
}
