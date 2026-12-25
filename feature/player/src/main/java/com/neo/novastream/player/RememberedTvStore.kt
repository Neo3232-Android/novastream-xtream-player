package com.neo.novastream.player

import android.content.Context

/** Persistence for the remembered TV (identity + LAN control
 *  URLs only, never stream credentials). */
object RememberedTvStore {

    private const val PREFS = "remembered_tv"
    private const val KEY = "tv"

    fun load(context: Context): Dlna.Device? = RememberedTv.decode(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty(),
    )

    fun save(context: Context, device: Dlna.Device) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, RememberedTv.encode(device)).apply()
    }

    fun forget(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY).apply()
    }

}
