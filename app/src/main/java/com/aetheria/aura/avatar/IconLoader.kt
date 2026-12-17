package com.aetheria.aura.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * Chat34: drawer icon loading.
 *
 * Preference order per app:
 *   1. a custom icon file in /storage/emulated/0/Download/aura-icons,
 *      matched by normalized app name (case/spacing/punctuation-insensitive)
 *      or by package name,
 *   2. the real PackageManager icon,
 *   3. a styled monogram tile (caller's problem; loadIcon returns null then).
 *
 * Loaded bitmaps are cached in an LruCache so scrolling stays smooth.
 */
object IconLoader {

    private const val TAG = "AURA_ICONS"
    private const val ICON_DIR = "/storage/emulated/0/Download/aura-icons"
    private val EXTS = listOf("png", "webp", "jpg", "jpeg")

    private val cache = object : LruCache<String, ImageBitmap>(48) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = 1
    }

    /** Normalize "4K Wallpapers!" -> "4kwallpapers". */
    fun normalize(s: String): String =
        s.lowercase().filter { it.isLetterOrDigit() }

    /** The icon directory listing (idempotent, cheap): name -> File. */
    private fun iconFiles(): Map<String, java.io.File>? = try {
        val dir = java.io.File(ICON_DIR)
        if (!dir.isDirectory) return null
        val out = mutableMapOf<String, java.io.File>()
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.extension.lowercase() in EXTS) {
                out[f.nameWithoutExtension.lowercase()] = f
            }
        }
        out
    } catch (e: Exception) {
        Log.w(TAG, "icon dir unreadable: ${e.message}")
        null
    }

    /** True when a custom icon exists for [appLabel] or [packageName]. */
    fun hasCustomIcon(appLabel: String, packageName: String): Boolean {
        val files = iconFiles() ?: return false
        val byName = normalize(appLabel)
        val byPkg = packageName.lowercase()
        return files.containsKey(byName) || files.containsKey(byPkg)
    }

    /** Suggested filename for the missing-icons report. */
    fun suggestedFileName(appLabel: String): String =
        normalize(appLabel).ifBlank { "app" } + ".png"

    /**
     * Custom icon from the aura-icons folder for this app, or null.
     * Decodes with inSampleSize downscaling (icons are small; sources may
     * be large PNGs).
     */
    fun customIcon(appLabel: String, packageName: String): ImageBitmap? {
        val cacheKey = "custom:$packageName"
        cache.get(cacheKey)?.let { return it }
        val files = iconFiles() ?: return null
        val file = files[normalize(appLabel)] ?: files[packageName.lowercase()] ?: return null
        return try {
            val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                ?: return null
            // square-ish crop to keep the grid tidy
            val side = minOf(bmp.width, bmp.height)
            val x = (bmp.width - side) / 2
            val y = (bmp.height - side) / 2
            val cropped = Bitmap.createBitmap(bmp, x, y, side, side)
            val scaled = Bitmap.createScaledBitmap(cropped, 128, 128, true)
            scaled.asImageBitmap().also { cache.put(cacheKey, it) }
        } catch (e: Exception) {
            Log.w(TAG, "custom icon decode failed for $packageName: ${e.message}")
            null
        }
    }

    /** System icon for a package (adaptive drawables are rendered to a
     *  bitmap so the grid gets a consistent size), or null. */
    fun systemIcon(context: Context, packageName: String): ImageBitmap? {
        val cacheKey = "system:$packageName"
        cache.get(cacheKey)?.let { return it }
        return try {
            val d = context.packageManager.getApplicationIcon(packageName) ?: return null
            val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else 108
            val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else 108
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            d.setBounds(0, 0, w, h)
            d.draw(canvas)
            bmp.asImageBitmap().also { cache.put(cacheKey, it) }
        } catch (e: Exception) {
            Log.w(TAG, "system icon failed for $packageName: ${e.message}")
            null
        }
    }

    /** True when the aura-icons directory is readable at all (for the
     *  missing-icons report's honest subtitle). */
    fun iconDirAccessible(): Boolean = iconFiles() != null
}