package com.aman.music.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Saves a track that its source allows to be downloaded, then adds it to the library like any imported song.
 * Android 10+: Music/A.D music in shared storage (no storage permission needed). Older Android: the app's own music folder.
 * Never deletes anything except a half-written file of its own when a download fails.
 */
object OnlineDownloader {
    private class Dest(val uri: String, val out: OutputStream, private val ctx: Context, private val media: Uri?, private val file: File?) {
        fun finish() {
            if (media != null) ctx.contentResolver.update(media, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        fun abort() { runCatching { if (media != null) ctx.contentResolver.delete(media, null, null) else file?.delete() } }
    }

    private fun create(ctx: Context, name: String): Dest {
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/A.D music"); put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val u = ctx.contentResolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: throw IOException("Could not create the file.")
            val o = ctx.contentResolver.openOutputStream(u) ?: throw IOException("Could not open the file for writing.")
            return Dest(u.toString(), o, ctx, u, null)
        }
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: ctx.filesDir
        dir.mkdirs()
        var f = File(dir, name); var n = 1
        while (f.exists()) { f = File(dir, name.substringBeforeLast('.') + " ($n).mp3"); n++ }
        return Dest(Uri.fromFile(f).toString(), FileOutputStream(f), ctx, null, f)
    }

    /** Returns the saved title. Throws IOException with a plain message when it cannot be saved. */
    suspend fun download(ctx: Context, t: OnlineTrack, onProgress: (Float) -> Unit): String = withContext(Dispatchers.IO) {
        val url = t.downloadUrl ?: throw IOException("This track does not allow downloads.")
        val dao = MusicDb.get(ctx).dao()
        if (dao.allSongsOnce().any { it.title.equals(t.title, true) && it.artist.equals(t.artist, true) })
            throw IOException("“${t.title}” is already in your library.")
        val artist = t.artist.ifBlank { "Unknown artist" }
        val name = "$artist - ${t.title}".replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120) + ".mp3"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000; conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", OnlineApi.UA)
        try {
            if (conn.responseCode !in 200..299) throw IOException("Download failed (server answered ${conn.responseCode}).")
            val total = conn.contentLengthLong
            val dest = create(ctx, name)
            try {
                dest.out.use { out ->
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024); var done = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                dest.finish()
            } catch (e: Exception) { dest.abort(); throw e }
            dao.insertSong(Song(
                uri = dest.uri, title = t.title, artist = artist, album = t.album.ifBlank { "Unknown album" },
                durationMs = t.durationMs, albumArtist = artist
            ))
            t.title
        } finally { conn.disconnect() }
    }
}
