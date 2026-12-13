package com.fsck.k9.storage.messages

private const val DEFAULT_CHUNK_SIZE = 500
private const val MAX_CHUNK_SIZE = 1000

fun <T> performChunkedOperation(
    arguments: Collection<T>,
    argumentTransformation: (T) -> String,
    chunkSize: Int = DEFAULT_CHUNK_SIZE,
    operation: (selectionSet: String, selectionArguments: Array<String>) -> Unit,
) {
    require(arguments.isNotEmpty()) { "'arguments' must not be empty" }
    require(chunkSize in 1..MAX_CHUNK_SIZE) { "'chunkSize' needs to be in 1..$MAX_CHUNK_SIZE" }

    arguments.asSequence()
        .map(argumentTransformation)
        .chunked(chunkSize)
        .forEach { selectionArguments ->
            val selectionSet = selectionArguments.indices
                .joinToString(separator = ",", prefix = "IN (", postfix = ")") { "?" }

            operation(selectionSet, selectionArguments.toTypedArray())
        }
}
