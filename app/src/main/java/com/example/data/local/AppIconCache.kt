package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * Caches installed app launcher icons to internal filesDir so uninstalled apps retain
 * their visual identity in Activity Reports after removal from PackageManager.
 */
object AppIconCache {
    private const val TAG = "AppIconCache"
    private const val DIR_NAME = "app_icons"

    fun cacheIcon(context: Context, packageName: String, drawable: Drawable): String? {
        return try {
            val baseDir = File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }
            val safeName = packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".png"
            val targetFile = File(baseDir, safeName).canonicalFile
            val canonicalBase = baseDir.canonicalFile
            if (!targetFile.path.startsWith(canonicalBase.path + File.separator)) {
                Log.w(TAG, "Refused unsafe icon cache path for $packageName")
                return null
            }
            if (targetFile.exists() && targetFile.length() > 0L) {
                return targetFile.absolutePath
            }
            val bitmap = drawableToBitmap(drawable, sizePx = 96)
            FileOutputStream(targetFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            targetFile.absolutePath
        } catch (e: Exception) {
            Log.w(TAG, "Failed caching icon for $packageName: ${e.message}")
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
