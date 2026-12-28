package receptor.core.socket

class SocketPlaces(private val maxPerUid: Int) {
    private val taken = mutableMapOf<Int, Int>()

    @Synchronized
    fun tryTake(uid: Int): Boolean {
        val count = taken[uid] ?: 0
        if (count >= maxPerUid) return false
        taken[uid] = count + 1
        return true
    }

    @Synchronized
    fun giveBack(uid: Int) {
        val left = checkNotNull(taken[uid]) { "no place to give back" } - 1
        if (left == 0) taken.remove(uid) else taken[uid] = left
    }
}
