package com.expressive.keyboard

/**
 * The objects the patches of kb.scene changed, in order. Kept by the live state, so a snapshot for drawing can take over only
 * these and does not have to look at every object. Used under the lock of the live state.
 */
internal class SceneJournal {
    private val ring = arrayOfNulls<SceneObject>(SIZE)

    /** How many changes were ever added. */
    var end = 0L
        private set

    fun add(o: SceneObject) {
        ring[(end and MASK).toInt()] = o
        end++
    }

    /** True when every change since [from] is still kept. */
    fun holds(from: Long): Boolean = from >= 0L && end - from <= SIZE

    fun get(at: Long): SceneObject = ring[(at and MASK).toInt()]!!

    private companion object {
        const val SIZE = 8192
        const val MASK = 8191L
    }
}

/**
 * The visible objects of one drawn snapshot, in the order of its object map, so that hidden objects are not walked every frame.
 * Only the thread that owns the snapshot touches it.
 */
internal class ShownObjects(map: Map<String, SceneObject>) {
    private val items: Array<SceneObject> = map.values.toTypedArray()
    private val bits = java.util.BitSet(items.size)
    private val list = ArrayList<SceneObject>()
    private var dirty = true

    init {
        for (i in items.indices) {
            items[i].slot = i
            if (items[i].visible) bits.set(i)
        }
    }

    /** Puts [next] where [old] was. False when [old] is not part of this list. */
    fun replace(old: SceneObject, next: SceneObject): Boolean {
        val i = old.slot
        if (i < 0 || i >= items.size || items[i] !== old) return false
        next.slot = i
        items[i] = next
        bits.set(i, next.visible)
        dirty = true
        return true
    }

    fun visible(): ArrayList<SceneObject> {
        if (dirty) {
            list.clear()
            var i = bits.nextSetBit(0)
            while (i >= 0) {
                list.add(items[i])
                i = bits.nextSetBit(i + 1)
            }
            dirty = false
        }
        return list
    }
}
