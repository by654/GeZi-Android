package com.gezi.downloader.ui.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.gezi.downloader.AppContext
import com.gezi.downloader.R

object OverlayPermission {
    fun canDraw(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true

    fun requestIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun request(context: Context) {
        runCatching { context.startActivity(requestIntent(context)) }
            .onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
    }
}

object ClipOverlayController {
    private var currentView: View? = null
    private var currentKey: String? = null

    fun show(context: Context, link: String, onAccept: () -> Unit, onDismiss: () -> Unit): Boolean {
        if (!OverlayPermission.canDraw(context)) return false
        if (currentView != null && currentKey == link) return true
        hide()
        return try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val dark = runCatching {
                val mode = AppContext.settingsStore.themeMode
                mode == 1
            }.getOrDefault(false)
            val surface = if (dark) 0xFF22262E.toInt() else Color.WHITE
            val border = if (dark) 0xFF333844.toInt() else 0xFFDDE1EA.toInt()
            val textPrimary = if (dark) 0xFFE8EAF0.toInt() else 0xFF1F2430.toInt()
            val textSecondary = if (dark) 0xFFA8B0C0.toInt() else 0xFF6B7280.toInt()
            val solidBg = if (dark) 0xFFE8EAF0.toInt() else 0xFF1F2430.toInt()
            val solidFg = if (dark) 0xFF1A1D23.toInt() else Color.WHITE
            val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt() }

            val outer = FrameLayout(context)
            outer.setPadding(dp(12), dp(10), dp(12), 0)

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(10), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(surface)
                    setStroke(dp(1), border)
                }
                elevation = dp(10).toFloat()
            }

            val icon = ImageView(context).apply {
                setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            card.addView(icon, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(10) })

            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            val title = TextView(context).apply {
                text = "检测到链接，是否下载？"
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
            }
            val url = TextView(context).apply {
                text = link
                setTextColor(textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            texts.addView(title)
            texts.addView(url, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            card.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })

            fun actionButton(label: String, bg: Int, fg: Int, action: () -> Unit): TextView =
                TextView(context).apply {
                    text = label
                    setTextColor(fg)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(bg)
                    }
                    setOnClickListener {
                        hide()
                        action()
                    }
                }

            val dismiss = actionButton("忽略", if (dark) 0xFF2A3039.toInt() else 0xFFF1F3F8.toInt(), textSecondary) { onDismiss() }
            card.addView(dismiss, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
            val accept = actionButton("下载", solidBg, solidFg) { onAccept() }
            card.addView(accept, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            outer.addView(card, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = statusBarHeight(context) + dp(4)
            }
            wm.addView(outer, lp)
            currentView = outer
            currentKey = link
            true
        } catch (_: Throwable) {
            hide()
            false
        }
    }

    fun hide() {
        val view = currentView ?: return
        currentView = null
        currentKey = null
        runCatching {
            val ctx = view.context
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(view)
        }
    }

    private fun statusBarHeight(context: Context): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
}
