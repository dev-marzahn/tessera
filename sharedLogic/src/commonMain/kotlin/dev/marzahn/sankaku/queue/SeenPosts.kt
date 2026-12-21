package dev.marzahn.sankaku.queue

import kotlin.time.Instant

internal class SeenPosts(
  private val limit: Int,
  initialCapacity: Int = MIN_CAPACITY,
) {
  private var ids = arrayOfNulls<String>(initialCapacity.coerceAtLeast(MIN_CAPACITY))
  private var times = LongArray(ids.size)
  private var order = SlotOrder(ids.size)
  private var idTable = SlotHashTable(ids.size)
  private var md5Index = CompactMd5Index(ids.size)

  private var freeHead = NONE
  private var allocated = 0
  var size: Int = 0
    private set

  fun load(id: String, md5: String?, atNanos: Long) {
    replace(id, findSlot(id), md5, atNanos)
  }

  fun record(postId: String, md5: String?, atNanos: Long) {
    val existing = findSlot(postId)
    if (existing != NONE && md5 == null) {
      times[existing] = atNanos
      order.moveToTail(existing)
      md5Index.onTimeChanged(existing, times)
      return
    }
    replace(postId, existing, md5, atNanos)
  }

  fun lastSeenNanos(postId: String, md5: String?): Long {
    val slot = findSlot(postId)
    var best = if (slot == NONE) NO_TIME else times[slot]
    if (md5 != null) {
      val md5At = md5Index.lastSeenNanos(md5, times)
      if (md5At != NO_TIME && (best == NO_TIME || md5At > best)) best = md5At
    }
    return best
  }

  fun countSince(fromNanos: Long, excludePrefix: String): Int {
    var count = 0
    var cur = order.head
    while (cur != NONE) {
      val id = checkNotNull(ids[cur])
      if (times[cur] >= fromNanos && !id.startsWith(excludePrefix)) count++
      cur = order.nextOf(cur)
    }
    return count
  }

  fun pruneBefore(cutoffNanos: Long) {
    var cur = order.head
    while (cur != NONE) {
      val after = order.nextOf(cur)
      if (times[cur] < cutoffNanos) removeSlot(cur)
      cur = after
    }
  }

  fun clear() {
    ids = arrayOfNulls(MIN_CAPACITY)
    times = LongArray(MIN_CAPACITY)
    order = SlotOrder(MIN_CAPACITY)
    idTable = SlotHashTable(MIN_CAPACITY)
    md5Index = CompactMd5Index(MIN_CAPACITY)
    freeHead = NONE
    allocated = 0
    size = 0
  }

  fun toList(): List<SeenPost> {
    val result = ArrayList<SeenPost>(size)
    var cur = order.head
    while (cur != NONE) {
      result.add(SeenPost(checkNotNull(ids[cur]), md5Index.md5At(cur), fromEpochNanos(times[cur])))
      cur = order.nextOf(cur)
    }
    return result
  }

  fun snapshot(): PostsSnapshot {
    val count = size
    val destIds = Array(count) { "" }
    val destMd5s = PackedMd5s(count)
    val destSeconds = LongArray(count)
    var index = 0
    var cur = order.head
    while (cur != NONE) {
      destIds[index] = checkNotNull(ids[cur])
      md5Index.copyTo(cur, destMd5s, index)
      destSeconds[index] = times[cur].floorDiv(NANOS_PER_SECOND)
      index++
      cur = order.nextOf(cur)
    }
    return PostsSnapshot(destIds, destMd5s, destSeconds)
  }

  private fun findSlot(id: String): Int {
    val pos = idTable.findPos(idHash(id)) { ids[it] == id }
    return if (pos == NONE) NONE else idTable.at(pos)
  }

  private fun replace(id: String, existing: Int, md5: String?, atNanos: Long) {
    if (limit <= 0) return
    if (existing != NONE) removeSlot(existing)
    while (size >= limit) removeSlot(order.head)
    val slot = if (freeHead != NONE) {
      freeHead.also { freeHead = order.nextOf(it) }
    } else {
      if (allocated >= ids.size) {
        val doubled = (ids.size * 2).coerceAtLeast(MIN_CAPACITY)
        val target = minOf(doubled, maxOf(limit, allocated + 1))
        ids = ids.copyOf(target)
        times = times.copyOf(target)
        order.grow(target)
        md5Index.grow(target)
      }
      allocated++
    }
    ids[slot] = id
    times[slot] = atNanos
    md5Index.storeAndIndex(slot, md5, times)
    order.linkTail(slot)
    size++
    idTable.insertUnique(slot, idHash(id)) { idHash(checkNotNull(ids[it])) }
  }

  private fun removeSlot(slot: Int) {
    order.unlink(slot)
    val idPos = idTable.findPos(idHash(checkNotNull(ids[slot]))) { it == slot }
    if (idPos != NONE) idTable.deleteAt(idPos) { idHash(checkNotNull(ids[it])) }
    md5Index.remove(slot, times)
    ids[slot] = null
    order.setNext(slot, freeHead)
    freeHead = slot
    size--
  }

  companion object {
    const val NO_TIME: Long = Long.MIN_VALUE
  }
}

private class SlotOrder(capacity: Int) {
  private var prev = IntArray(capacity)
  private var next = IntArray(capacity)
  var head: Int = NONE
    private set
  private var tail = NONE

  fun grow(target: Int) {
    prev = prev.copyOf(target)
    next = next.copyOf(target)
  }

  fun nextOf(slot: Int): Int = next[slot]

  fun setNext(slot: Int, nextSlot: Int) {
    next[slot] = nextSlot
  }

  fun linkTail(slot: Int) {
    prev[slot] = tail
    next[slot] = NONE
    if (tail != NONE) next[tail] = slot else head = slot
    tail = slot
  }

  fun unlink(slot: Int) {
    val p = prev[slot]
    val n = next[slot]
    if (p != NONE) next[p] = n else head = n
    if (n != NONE) prev[n] = p else tail = p
  }

  fun moveToTail(slot: Int) {
    if (slot == tail) return
    unlink(slot)
    linkTail(slot)
  }
}

internal class PackedMd5s(capacity: Int) {
  private var kinds = ByteArray(capacity)
  private var his = LongArray(capacity)
  private var los = LongArray(capacity)
  private val raw = HashMap<Int, String>(0)

  fun grow(target: Int) {
    kinds = kinds.copyOf(target)
    his = his.copyOf(target)
    los = los.copyOf(target)
  }

  fun kindAt(index: Int): Byte = kinds[index]

  fun isHex(index: Int): Boolean = kinds[index] == KIND_HEX || kinds[index] == KIND_RAW_HEX

  fun hexAt(index: Int): HexMd5 = HexMd5(his[index], los[index])

  fun hexHashAt(index: Int): Int = hexHash(his[index], los[index])

  fun matchesHex(index: Int, hi: Long, lo: Long): Boolean = his[index] == hi && los[index] == lo

  fun storeHex(index: Int, hi: Long, lo: Long, rawValue: String? = null) {
    his[index] = hi
    los[index] = lo
    if (rawValue != null) {
      kinds[index] = KIND_RAW_HEX
      raw[index] = rawValue
    } else {
      kinds[index] = KIND_HEX
    }
  }

  fun storeRaw(index: Int, rawValue: String) {
    kinds[index] = KIND_RAW
    raw[index] = rawValue
  }

  fun clearSlot(index: Int): String? {
    kinds[index] = KIND_NONE
    return raw.remove(index)
  }

  fun md5At(index: Int): String? = when (kinds[index]) {
    KIND_NONE -> null
    KIND_HEX -> formatHexMd5(his[index], los[index])
    else -> raw.getValue(index)
  }

  fun copySlot(srcIndex: Int, dest: PackedMd5s, destIndex: Int) {
    val kind = kinds[srcIndex]
    dest.kinds[destIndex] = kind
    dest.his[destIndex] = his[srcIndex]
    dest.los[destIndex] = los[srcIndex]
    if (kind == KIND_RAW || kind == KIND_RAW_HEX) dest.raw[destIndex] = raw.getValue(srcIndex)
  }

  companion object {
    const val KIND_NONE: Byte = 0
    const val KIND_HEX: Byte = 1
    const val KIND_RAW_HEX: Byte = 2
    const val KIND_RAW: Byte = 3
  }
}

internal data class HexMd5(val hi: Long, val lo: Long)

private class CompactMd5Index(capacity: Int) {
  private val md5s = PackedMd5s(capacity)
  private val table = SlotHashTable(capacity)
  private val duplicateHex = HashMap<HexMd5, MutableList<Int>>(0)
  private val rawIndex = HashMap<String, MutableList<Int>>(0)

  fun grow(target: Int) = md5s.grow(target)

  fun storeAndIndex(slot: Int, md5: String?, times: LongArray) {
    if (md5 == null) {
      md5s.clearSlot(slot)
      return
    }
    val parsed = parseHexMd5(md5)
    if (parsed == null) {
      md5s.storeRaw(slot, md5)
      rawIndex.getOrPut(md5.lowercase()) { ArrayList(1) }.add(slot)
      return
    }
    md5s.storeHex(slot, parsed.hi, parsed.lo, rawValue = if (parsed.hasUpper) md5 else null)
    insertHex(slot, parsed.hi, parsed.lo, times)
  }

  fun onTimeChanged(slot: Int, times: LongArray) {
    if (!md5s.isHex(slot)) return
    val key = md5s.hexAt(slot)
    val group = duplicateHex[key] ?: return
    val pos = findHexPos(key.hi, key.lo)
    if (pos != NONE) table.setAt(pos, latestSlot(group, times))
  }

  fun remove(slot: Int, times: LongArray) {
    val kind = md5s.kindAt(slot)
    val removedRaw = md5s.clearSlot(slot)
    when (kind) {
      PackedMd5s.KIND_NONE -> Unit
      PackedMd5s.KIND_RAW -> removedRaw?.lowercase()?.let { key ->
        val group = rawIndex[key] ?: return@let
        group.remove(slot)
        if (group.isEmpty()) rawIndex.remove(key)
      }
      else -> removeHex(slot, times)
    }
  }

  fun lastSeenNanos(md5: String, times: LongArray): Long {
    val parsed = parseHexMd5(md5)
    return if (parsed != null) {
      val pos = findHexPos(parsed.hi, parsed.lo)
      if (pos == NONE) SeenPosts.NO_TIME else times[table.at(pos)]
    } else {
      val group = rawIndex[md5.lowercase()]
      if (group == null) SeenPosts.NO_TIME else times[latestSlot(group, times)]
    }
  }

  fun md5At(slot: Int): String? = md5s.md5At(slot)

  fun copyTo(slot: Int, dest: PackedMd5s, destIndex: Int) = md5s.copySlot(slot, dest, destIndex)

  private fun findHexPos(hi: Long, lo: Long): Int =
    table.findPos(hexHash(hi, lo)) { md5s.matchesHex(it, hi, lo) }

  private fun insertHex(slot: Int, hi: Long, lo: Long, times: LongArray) {
    val existingPos = findHexPos(hi, lo)
    if (existingPos != NONE) {
      val existing = table.at(existingPos)
      duplicateHex.getOrPut(HexMd5(hi, lo)) { mutableListOf(existing) }.add(slot)
      if (times[slot] >= times[existing]) table.setAt(existingPos, slot)
      return
    }
    table.insertUnique(slot, hexHash(hi, lo), md5s::hexHashAt)
  }

  private fun removeHex(slot: Int, times: LongArray) {
    val key = md5s.hexAt(slot)
    val pos = findHexPos(key.hi, key.lo)
    if (pos == NONE) return
    val group = duplicateHex[key]
    if (group != null) {
      group.remove(slot)
      if (group.size == 1) {
        table.setAt(pos, group[0])
        duplicateHex.remove(key)
      } else {
        table.setAt(pos, latestSlot(group, times))
      }
      return
    }
    table.deleteAt(pos, md5s::hexHashAt)
  }
}

private class SlotHashTable(expectedEntries: Int) {
  private var table = IntArray(tableSizeFor(expectedEntries)) { NONE }
  private var count = 0

  fun at(pos: Int): Int = table[pos]

  fun setAt(pos: Int, slot: Int) {
    table[pos] = slot
  }

  inline fun findPos(hash: Int, matches: (Int) -> Boolean): Int {
    val slots = table
    val mask = slots.size - 1
    var pos = hash and mask
    while (true) {
      val slot = slots[pos]
      if (slot == NONE) return NONE
      if (matches(slot)) return pos
      pos = (pos + 1) and mask
    }
  }

  inline fun insertUnique(slot: Int, hash: Int, hashOf: (Int) -> Int) {
    if (count + 1 >= (table.size * LOAD_NUMERATOR) / LOAD_DENOMINATOR) rehash(hashOf)
    placeIn(table, slot, hash)
    count++
  }

  inline fun deleteAt(startPos: Int, homeOf: (Int) -> Int) {
    val slots = table
    val mask = slots.size - 1
    var hole = startPos
    var cur = (hole + 1) and mask
    while (true) {
      val slot = slots[cur]
      if (slot == NONE) {
        slots[hole] = NONE
        count--
        return
      }
      val home = homeOf(slot) and mask
      if (((hole - home) and mask) < ((cur - home) and mask)) {
        slots[hole] = slot
        hole = cur
      }
      cur = (cur + 1) and mask
    }
  }

  inline fun rehash(hashOf: (Int) -> Int) {
    val old = table
    val grown = IntArray(old.size * 2) { NONE }
    for (slot in old) {
      if (slot != NONE) placeIn(grown, slot, hashOf(slot))
    }
    table = grown
  }

  fun placeIn(slots: IntArray, slot: Int, hash: Int) {
    val mask = slots.size - 1
    var pos = hash and mask
    while (slots[pos] != NONE) pos = (pos + 1) and mask
    slots[pos] = slot
  }
}

internal class PostsSnapshot(
  private val ids: Array<String>,
  private val md5s: PackedMd5s,
  private val epochSeconds: LongArray,
) {
  val size: Int get() = ids.size

  fun isNotEmpty(): Boolean = ids.isNotEmpty()

  fun idAt(index: Int): String = ids[index]

  fun md5At(index: Int): String? = md5s.md5At(index)

  fun epochSecondsAt(index: Int): Long = epochSeconds[index]
}

private data class ParsedHexMd5(val hi: Long, val lo: Long, val hasUpper: Boolean)

private const val NONE = -1
private const val MIN_CAPACITY = 16
private const val MIN_TABLE_SIZE = 32
private const val LOAD_NUMERATOR = 4
private const val LOAD_DENOMINATOR = 5
private const val HEX_MD5_LENGTH = 32
private const val HEX_HALF_LENGTH = 16
private const val HEX_SHIFT = 4
private const val HEX_MASK = 0xFL
private const val HASH_SHIFT = 16
private const val LONG_HALF_BITS = 32
private const val MIX_PRIME_1 = -0x7a143595
private const val MIX_PRIME_2 = -0x3d4d51cb
private const val MIX_SHIFT_2 = 13
private const val HEX_DIGITS = "0123456789abcdef"
private const val NANOS_PER_SECOND = 1_000_000_000L
private const val MIN_NANO_EPOCH_SECONDS = -9_223_372_037L
private const val MIN_NANO_EPOCH_NANOS = 145_224_193
private const val MAX_NANO_EPOCH_SECONDS = 9_223_372_036L
private const val MAX_NANO_EPOCH_NANOS = 854_775_807

internal fun toEpochNanos(instant: Instant): Long {
  val seconds = instant.epochSeconds
  val nanos = instant.nanosecondsOfSecond
  val aboveMin = seconds > MIN_NANO_EPOCH_SECONDS ||
    (seconds == MIN_NANO_EPOCH_SECONDS && nanos >= MIN_NANO_EPOCH_NANOS)
  val belowMax = seconds < MAX_NANO_EPOCH_SECONDS ||
    (seconds == MAX_NANO_EPOCH_SECONDS && nanos <= MAX_NANO_EPOCH_NANOS)
  require(aboveMin && belowMax) { "Instant out of Long epoch-nanos range: $instant" }
  return if (seconds == MIN_NANO_EPOCH_SECONDS) {
    (seconds + 1) * NANOS_PER_SECOND - (NANOS_PER_SECOND - nanos)
  } else {
    seconds * NANOS_PER_SECOND + nanos
  }
}

internal fun fromEpochNanos(nanos: Long): Instant =
  Instant.fromEpochSeconds(nanos.floorDiv(NANOS_PER_SECOND), nanos.mod(NANOS_PER_SECOND))

private fun tableSizeFor(entries: Int): Int {
  var cap = MIN_TABLE_SIZE
  while (entries >= (cap * LOAD_NUMERATOR) / LOAD_DENOMINATOR) cap = cap shl 1
  return cap
}

private fun idHash(id: String): Int {
  val h = id.hashCode()
  return h xor (h ushr HASH_SHIFT)
}

private fun hexHash(hi: Long, lo: Long): Int {
  var h = (hi xor (hi ushr LONG_HALF_BITS) xor lo xor (lo ushr LONG_HALF_BITS)).toInt()
  h = (h xor (h ushr HASH_SHIFT)) * MIX_PRIME_1
  h = (h xor (h ushr MIX_SHIFT_2)) * MIX_PRIME_2
  return h xor (h ushr HASH_SHIFT)
}

private fun parseHexMd5(value: String): ParsedHexMd5? {
  var hi = 0L
  var lo = 0L
  var hasUpper = false
  var valid = value.length == HEX_MD5_LENGTH
  var i = 0
  while (valid && i < HEX_MD5_LENGTH) {
    val c = value[i]
    val nibble = when (c) {
      in '0'..'9' -> c - '0'
      in 'a'..'f' -> c - 'a' + 10
      in 'A'..'F' -> {
        hasUpper = true
        c - 'A' + 10
      }
      else -> -1
    }
    if (nibble < 0) {
      valid = false
    } else if (i < HEX_HALF_LENGTH) {
      hi = (hi shl HEX_SHIFT) or nibble.toLong()
    } else {
      lo = (lo shl HEX_SHIFT) or nibble.toLong()
    }
    i++
  }
  return if (valid) ParsedHexMd5(hi, lo, hasUpper) else null
}

private fun formatHexMd5(hi: Long, lo: Long): String {
  val chars = CharArray(HEX_MD5_LENGTH)
  writeHexLong(chars, 0, hi)
  writeHexLong(chars, HEX_HALF_LENGTH, lo)
  return chars.concatToString()
}

private fun latestSlot(slots: List<Int>, times: LongArray): Int {
  var best = slots[0]
  for (i in 1 until slots.size) {
    val candidate = slots[i]
    if (times[candidate] >= times[best]) best = candidate
  }
  return best
}

private fun writeHexLong(out: CharArray, offset: Int, value: Long) {
  for (i in 0 until HEX_HALF_LENGTH) {
    out[offset + i] = HEX_DIGITS[((value ushr ((HEX_HALF_LENGTH - 1 - i) * HEX_SHIFT)) and HEX_MASK).toInt()]
  }
}
