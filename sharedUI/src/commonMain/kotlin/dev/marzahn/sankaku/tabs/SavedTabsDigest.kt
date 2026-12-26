package dev.marzahn.sankaku.tabs

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.AbstractEncoder
import kotlinx.serialization.modules.EmptySerializersModule
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.serializer
import okio.ByteString
import okio.HashingSink
import okio.blackholeSink
import okio.buffer

internal fun savedTabsDigest(saved: SavedTabs): ByteString =
  DigestEncoder().apply { serializer<SavedTabs>().serialize(this, saved) }.finish()

@OptIn(ExperimentalSerializationApi::class)
@Suppress("TooManyFunctions")
private class DigestEncoder : AbstractEncoder() {
  override val serializersModule: SerializersModule = EmptySerializersModule()

  private val hashing = HashingSink.sha256(blackholeSink())
  private val sink = hashing.buffer()

  override fun encodeNull() {
    sink.writeByte(TAG_NULL)
  }

  override fun encodeNotNullMark() {
    sink.writeByte(TAG_PRESENT)
  }

  override fun encodeBoolean(value: Boolean) {
    sink.writeByte(if (value) 1 else 0)
  }

  override fun encodeByte(value: Byte) {
    sink.writeByte(value.toInt())
  }

  override fun encodeShort(value: Short) {
    sink.writeShort(value.toInt())
  }

  override fun encodeInt(value: Int) {
    sink.writeInt(value)
  }

  override fun encodeLong(value: Long) {
    sink.writeLong(value)
  }

  override fun encodeFloat(value: Float) {
    sink.writeInt(value.toBits())
  }

  override fun encodeDouble(value: Double) {
    sink.writeLong(value.toBits())
  }

  override fun encodeChar(value: Char) {
    sink.writeShort(value.code)
  }

  override fun encodeString(value: String) {
    sink.writeInt(value.length)
    sink.writeUtf8(value)
  }

  override fun encodeEnum(enumDescriptor: SerialDescriptor, index: Int) {
    sink.writeInt(index)
  }

  override fun beginCollection(descriptor: SerialDescriptor, collectionSize: Int) =
    super.beginCollection(descriptor, collectionSize).also { sink.writeInt(collectionSize) }

  fun finish(): ByteString {
    sink.flush()
    return hashing.hash
  }

  private companion object {
    const val TAG_NULL = 0
    const val TAG_PRESENT = 1
  }
}
