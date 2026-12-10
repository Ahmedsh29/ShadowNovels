package com.lagradost.quicknovel.util

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.TransactionTooLargeException
import android.text.Spanned
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.Toast.LENGTH_LONG
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.MenuRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.view.menu.MenuBuilder
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.graphics.alpha
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.core.text.HtmlCompat
import androidx.core.text.toSpanned
import androidx.core.view.forEach
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import coil3.dispose
import coil3.request.transformations
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import com.lagradost.quicknovel.BaseApplication.Companion.context
import com.lagradost.quicknovel.CommonActivity
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.ui.UiImage
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.databinding.ImageLayoutBinding
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.ui.UiText
import com.lagradost.quicknovel.ui.txt
import io.noties.markwon.image.AsyncDrawable
import java.io.File
import java.text.CharacterIterator
import java.text.StringCharacterIterator
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlin.math.sign
import androidx.core.graphics.drawable.toDrawable
import coil3.request.crossfade
import coil3.request.error
import coil3.request.placeholder

//import androidx.palette.graphics.Palette



fun getPlaceholder(context: Context): android.graphics.drawable.Drawable {
    return android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.parseColor("#212121"), Color.BLACK)
    ).apply {
        cornerRadius = 4.toPx.toFloat()
    }
}

fun ImageView?.setImage(
    url: String?,
    headers: Map<String, String>? = null,
    @DrawableRes
    errorImageDrawable: Int? = null,
    fadeIn: Boolean = true,
    radius: Int = 0,
    sample: Int = 3,
    //colorCallback: ((Palette) -> Unit)? = null
): Boolean {
    if (url.isNullOrBlank()) {
        this?.setImageDrawable(getPlaceholder(this.context))
        return false
    }
    this.setImage(
        UiImage.Image(url, headers, errorImageDrawable),
        errorImageDrawable,
        fadeIn,
        radius,
        sample,
        //colorCallback
    )
    return true
}

fun ImageView?.setImage(
    uiImage: UiImage?,
    @DrawableRes
    errorImageDrawable: Int? = null,
    fadeIn: Boolean = true,
    radius: Int = 0,
    sample: Int = 3,
    skipCache: Boolean = true,

    //colorCallback: ((Palette) -> Unit)? = null,
): Boolean {
    if (this == null || uiImage == null) {
        this?.dispose()
        return false
    }
    val transformations = if (radius > 0) listOf(
        BlurTransformation(
            scale = sample.toFloat(),
            radius = radius
        )
    ) else emptyList()

    val placeholder = getPlaceholder(context)
    
    when (uiImage) {
        is UiImage.Image -> {
            this.loadImage(uiImage.url, uiImage.headers) {
                if (fadeIn) crossfade(300)
                placeholder(placeholder)
                if (uiImage.errorDrawable != null) {
                    error(uiImage.errorDrawable)
                }
                transformations(transformations)
            }
        }

        is UiImage.Bitmap -> {
            this.loadImage(uiImage.bitmap) {
                if (fadeIn) crossfade(300)
                placeholder(placeholder)
                transformations(transformations)
            }
        }

        is UiImage.Drawable -> {
            this.loadImage(uiImage.resId) {
                if (fadeIn) crossfade(300)
                placeholder(placeholder)
                transformations(transformations)
            }
        }
    }
    return true
    /*val glideImage=
        (uiImage as? UiImage.Drawable)?.resId ?: (uiImage as? UiImage.Bitmap)?.bitmap
        ?: (uiImage as? UiImage.Image)?.let { image ->
            val glideHeaders = LazyHeaders.Builder().apply {
                image.headers?.forEach {
                    addHeader(it.key, it.value)
                }
            }.build()

            GlideUrl(image.url, glideHeaders)
        } ?: return false

    return try {
        var builder = GlideApp.with(this)
            .load(glideImage)
            .skipMemoryCache(skipCache)
            .diskCacheStrategy(DiskCacheStrategy.ALL).let { req ->
                if (fadeIn)
                    req.transition(DrawableTransitionOptions.withCrossFade())
                else req
            }

        if (radius > 0) {
            builder = builder.apply(bitmapTransform(BlurTransformation(radius, sample)))
        }

        /*if (colorCallback != null) {
            builder = builder.listener(object : RequestListener<Drawable> {
                @SuppressLint("CheckResult")
                override fun onResourceReady(
                    resource: Drawable?,
                    model: Any?,
                    target: Target<Drawable>?,
                    dataSource: DataSource?,
                    isFirstResource: Boolean
                ): Boolean {
                    resource?.toBitmapOrNull()
                        ?.let { bitmap ->
                            createPaletteAsync(
                                identifier,
                                bitmap,
                                colorCallback
                            )
                        }
                    return false
                }

                @SuppressLint("CheckResult")
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>?,
                    isFirstResource: Boolean
                ): Boolean {
                    return false
                }
            })
        }*/

        val res = if (errorImageDrawable != null)
            builder.error(errorImageDrawable).into(this)
        else
            builder.into(this)
        res.clearOnDetach()

        true
    } catch (e: Exception) {
        logError(e)
        false
    }*/
}

/*fun ImageView?.setImage(
    url: String?,
    referer: String? = null,
    headers: Map<String, String>? = null,
    @DrawableRes
    errorImageDrawable: Int? = null,
    blur: Boolean = false,
    skipCache: Boolean = true,
    fade: Boolean = true
): Boolean {
    if (this == null || url.isNullOrBlank()) return false
    val allHeaders =
        (headers ?: emptyMap()) + (referer?.let { mapOf("referer" to referer) } ?: emptyMap())

    // Using the normal GlideUrl(url) { allHeaders } will refresh the image
    // causing flashing when downloading novels, hence why this is used instead
    val glideHeaders = LazyHeaders.Builder().apply {
        allHeaders.forEach {
            addHeader(it.key, it.value)
        }
    }.build()
    val glideUrl = GlideUrl(url, glideHeaders)

    return try {
        val builder = Glide.with(this)
            .load(glideUrl)
            .let {
                if (fade)
                    it.transition(
                        DrawableTransitionOptions.withCrossFade()
                    ) else it
            }.let {
                if (blur)
                    it.apply(bitmapTransform(BlurTransformation(100, 3)))
                else
                    it
            }
            .skipMemoryCache(skipCache)
            .diskCacheStrategy(DiskCacheStrategy.ALL)

        val res = if (errorImageDrawable != null)
            builder.error(errorImageDrawable).into(this)
        else
            builder.into(this)
        res.clearOnDetach()

        true
    } catch (e: Exception) {
        logError(e)
        false
    }
}*/

