package com.ultracam.app.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Сохранение фото и видео в галерею (MediaStore; на Android 8-9 — в публичные папки). */
object MediaSaver {
    private const val ALBUM = "UltraCam"

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun savePhoto(ctx: Context, bmp: Bitmap, png: Boolean, quality: Int, tag: String): Uri? {
        val ext = if (png) "png" else "jpg"
        val mime = if (png) "image/png" else "image/jpeg"
        val name = "UltraCam_${tag}_${stamp()}.$ext"
        val fmt = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues()
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime)
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$ALBUM")
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                val os: OutputStream = resolver.openOutputStream(uri) ?: return null
                os.use { bmp.compress(fmt, quality, it) }
                val done = ContentValues()
                done.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, done, null, null)
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                null
            }
        } else {
            saveLegacy(ctx, Environment.DIRECTORY_PICTURES, name, mime, true) { out ->
                bmp.compress(fmt, quality, out)
            }
        }
    }

    fun saveVideo(ctx: Context, src: File, tag: String): Uri? {
        val name = "UltraCam_${tag}_${stamp()}.mp4"
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues()
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/$ALBUM")
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                val os: OutputStream = resolver.openOutputStream(uri) ?: return null
                os.use { out -> FileInputStream(src).use { it.copyTo(out) } }
                val done = ContentValues()
                done.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, done, null, null)
                src.delete()
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                null
            }
        } else {
            val r = saveLegacy(ctx, Environment.DIRECTORY_MOVIES, name, "video/mp4", false) { out ->
                FileInputStream(src).use { it.copyTo(out) }
            }
            if (r != null) src.delete()
            r
        }
    }

    fun saveRaw(ctx: Context, src: File, tag: String): Uri? {
        val name = "UltraCam_${tag}_${stamp()}.dng"
        val mime = "image/x-adobe-dng"
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues()
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime)
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$ALBUM")
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                val os: OutputStream = resolver.openOutputStream(uri) ?: return null
                os.use { out -> FileInputStream(src).use { it.copyTo(out) } }
                val done = ContentValues()
                done.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, done, null, null)
                src.delete()
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                null
            }
        } else {
            val r = saveLegacy(ctx, Environment.DIRECTORY_PICTURES, name, mime, true) { out ->
                FileInputStream(src).use { it.copyTo(out) }
            }
            if (r != null) src.delete()
            r
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(
        ctx: Context, dirType: String, name: String, mime: String, image: Boolean,
        writer: (OutputStream) -> Unit
    ): Uri? {
        return try {
            val dir = File(Environment.getExternalStoragePublicDirectory(dirType), ALBUM)
            if (!dir.exists()) dir.mkdirs()
            val f = File(dir, name)
            FileOutputStream(f).use { writer(it) }
            MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), arrayOf(mime), null)
            val values = ContentValues()
            values.put(MediaStore.MediaColumns.DATA, f.absolutePath)
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime)
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            val base = if (image) MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            ctx.contentResolver.insert(base, values) ?: Uri.fromFile(f)
        } catch (t: Throwable) {
            null
        }
    }
}
