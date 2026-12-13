package net.thunderbird.legacy.sqlite

/**
 * Column values for an insert or update, mirroring `android.content.ContentValues`.
 */
@Suppress("TooManyFunctions")
class ContentValues {
    private val values = LinkedHashMap<String, Any?>()

    fun put(key: String, value: String?) = set(key, value)
    fun put(key: String, value: Long?) = set(key, value)
    fun put(key: String, value: Int?) = set(key, value)
    fun put(key: String, value: Short?) = set(key, value)
    fun put(key: String, value: Byte?) = set(key, value)
    fun put(key: String, value: Double?) = set(key, value)
    fun put(key: String, value: Float?) = set(key, value)
    fun put(key: String, value: Boolean?) = set(key, value)
    fun put(key: String, value: ByteArray?) = set(key, value)
    fun putNull(key: String) = set(key, null)

    fun putAll(other: ContentValues) {
        values.putAll(other.values)
    }

    fun get(key: String): Any? = values[key]
    fun containsKey(key: String): Boolean = values.containsKey(key)
    fun remove(key: String) {
        values.remove(key)
    }

    fun size(): Int = values.size
    fun isEmpty(): Boolean = values.isEmpty()
    fun keySet(): Set<String> = values.keys
    fun valueSet(): Set<Map.Entry<String, Any?>> = values.entries

    private fun set(key: String, value: Any?) {
        values[key] = value
    }

    override fun toString(): String = values.keys.joinToString(prefix = "ContentValues[", postfix = "]")
}
