package com.deepy.pet.data

import android.content.Context
import android.content.SharedPreferences
import com.deepy.pet.pet.PetSize
import java.util.Calendar

/** Local pet preferences (standalone replacement for dsh-go's pet_prefs). */
class PetPrefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("pet_prefs", Context.MODE_PRIVATE)

    var packId: String
        get() = sp.getString(K_PACK, "deepy-whale") ?: "deepy-whale"
        set(v) { sp.edit().putString(K_PACK, v).apply() }

    var sizeKey: String
        get() = sp.getString(K_SIZE, "medium") ?: "medium"
        set(v) { sp.edit().putString(K_SIZE, v).apply() }

    var quiet: Boolean
        get() = sp.getBoolean(K_QUIET, false)
        set(v) { sp.edit().putBoolean(K_QUIET, v).apply() }

    var autoTuck: Boolean
        get() = sp.getBoolean(K_AUTO_TUCK, false)
        set(v) { sp.edit().putBoolean(K_AUTO_TUCK, v).apply() }

    var fade: Boolean
        get() = sp.getBoolean(K_FADE, true)
        set(v) { sp.edit().putBoolean(K_FADE, v).apply() }

    var alwaysShow: Boolean
        get() = sp.getBoolean(K_ALWAYS, true)
        set(v) { sp.edit().putBoolean(K_ALWAYS, v).apply() }

    var overlayEnabled: Boolean
        get() = sp.getBoolean(K_OVERLAY, false)
        set(v) { sp.edit().putBoolean(K_OVERLAY, v).apply() }

    var hiddenUntil: Long
        get() = sp.getLong(K_HIDDEN_UNTIL, 0L)
        set(v) { sp.edit().putLong(K_HIDDEN_UNTIL, v).apply() }

    var hasSeenWelcome: Boolean
        get() = sp.getBoolean(K_WELCOME, false)
        set(v) { sp.edit().putBoolean(K_WELCOME, v).apply() }

    /** Last docked side: "left" or "right". */
    var side: String
        get() = sp.getString(K_SIDE, "right") ?: "right"
        set(v) { sp.edit().putString(K_SIDE, v).apply() }

    /** Docked vertical center as a fraction of the usable screen height. */
    var yFraction: Float
        get() = sp.getFloat(K_Y, 0.72f)
        set(v) { sp.edit().putFloat(K_Y, v).apply() }

    fun hiddenAt(now: Long): Boolean = hiddenUntil > now

    fun hideFor(ms: Long, now: Long = System.currentTimeMillis()) {
        hiddenUntil = now + ms
    }

    fun hideToday(now: Long = System.currentTimeMillis()) {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        hiddenUntil = cal.timeInMillis
    }

    fun unhide() { hiddenUntil = 0L }

    /** Size key from prefs: preset name or custom:dp. */
    fun size(): String = sizeKey

    fun petSizeDp(): Float = PetSize.dpOf(sizeKey)

    companion object {
        private const val K_PACK = "pack_id"
        private const val K_SIZE = "size_key"
        private const val K_QUIET = "quiet"
        private const val K_FADE = "fade"
        private const val K_AUTO_TUCK = "auto_tuck"
        private const val K_ALWAYS = "always_show"
        private const val K_OVERLAY = "overlay_enabled"
        private const val K_HIDDEN_UNTIL = "hidden_until"
        private const val K_WELCOME = "seenv_welcome"
        private const val K_SIDE = "dock_side"
        private const val K_Y = "dock_y"
        const val HIDE_HOUR_MS = 60 * 60 * 1000L
    }
}
