package io.github.lorenzomontorsi.playsurf

import android.content.Context

object Prefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("playsurf", Context.MODE_PRIVATE)

    fun firmware(ctx: Context): String? = p(ctx).getString("firmware", null)
    fun setFirmware(ctx: Context, v: String?) = p(ctx).edit().putString("firmware", v).apply()

    fun padLayout(ctx: Context): String? = p(ctx).getString("pad_layout", null)
    fun setPadLayout(ctx: Context, v: String) = p(ctx).edit().putString("pad_layout", v).apply()

    fun padVisible(ctx: Context) = p(ctx).getBoolean("pad_visible", true)
    fun setPadVisible(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("pad_visible", v).apply()

    fun padOpacity(ctx: Context) = p(ctx).getFloat("pad_opacity", 0.6f)
    fun setPadOpacity(ctx: Context, v: Float) = p(ctx).edit().putFloat("pad_opacity", v).apply()

    fun showFps(ctx: Context) = p(ctx).getBoolean("show_fps", true)
    fun setShowFps(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("show_fps", v).apply()
}
