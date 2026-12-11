package ai.tambo.foundation.ngoma.bridge

import java.util.TreeSet

/**
 * TModeler's filter().coreBuild() returns wrong lists after any update/delete,
 * while iget(id) is always correct. So we keep the ids ourselves and read with iget.
 * Convention: every module lists records through an IdIndex, never through filter().
 */
class IdIndex<T>(private val load: (Long) -> T?) {
    private val ids = TreeSet<Long>()
    private var scanned = false

    private fun scanOnce() {
        if (scanned) return
        var id = 1L
        var misses = 0
        while (misses < 50) {
            if (load(id) != null) { ids.add(id); misses = 0 } else misses++
            id++
        }
        scanned = true
    }

    fun add(id: Long) { scanOnce(); ids.add(id) }
    fun remove(id: Long) { scanOnce(); ids.remove(id) }

    /** Every record that still exists, oldest first. */
    fun all(): List<T> { scanOnce(); return ids.mapNotNull { load(it) } }
}