package com.example.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.R
import com.example.models.WallpaperVariant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Cache leve em memória dos wallpapers da Home decodificados em RGB_565 (~1,8 MB cada em 1280×720)
 * fora da thread principal, evitando engasgos e alocação repetida nas trocas de tela.
 */
class HomeWallpaperCache(private val context: Context) {
    private val cache = ConcurrentHashMap<WallpaperVariant, ImageBitmap>()

    fun getCached(variant: WallpaperVariant): ImageBitmap? = cache[variant]

    suspend fun load(variant: WallpaperVariant): ImageBitmap? {
        cache[variant]?.let { return it }
        return withContext(Dispatchers.IO) {
            cache[variant]?.let { return@withContext it }
            val resId = resourceIdFor(variant)
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                inScaled = false
            }
            runCatching {
                BitmapFactory.decodeResource(context.resources, resId, opts)?.asImageBitmap()
            }.getOrNull()?.also { decoded ->
                cache[variant] = decoded
            }
        }
    }

    fun clear() {
        cache.clear()
    }

    companion object {
        fun resourceIdFor(variant: WallpaperVariant): Int = when (variant) {
            WallpaperVariant.STUDIO -> R.drawable.cruze_studio_wallpaper
            WallpaperVariant.SHOWROOM -> R.drawable.img_cruze_showroom
        }
    }
}
