package com.jakob.esputils.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns

data class DocumentInfo(val name: String, val size: Long)

/** Null if the other app does not tell. */
fun documentInfo(resolver: ContentResolver, uri: Uri): DocumentInfo? = runCatching {
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
        if (!it.moveToFirst()) null else DocumentInfo(it.getString(0) ?: "file", if (it.isNull(1)) 0 else it.getLong(1))
    }
}.getOrNull()

/** Name without its ending, and the text up to [max] bytes. Null if the other app does not hand it out. */
fun readDocument(resolver: ContentResolver, uri: Uri, max: Int): Pair<String, String>? = runCatching {
    val name = documentInfo(resolver, uri)?.name ?: "Import"
    val text = resolver.openInputStream(uri)?.use { input ->
        val bytes = ByteArray(max)
        var size = 0
        while (size < bytes.size) {
            val n = input.read(bytes, size, bytes.size - size)
            if (n < 0) break
            size += n
        }
        String(bytes, 0, size)
    } ?: return null
    name.substringBeforeLast('.').replace('_', ' ') to text
}.getOrNull()
