package com.deepy.pet.ui

import android.content.res.ColorStateList
import android.graphics.PorterDuff
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.deepy.pet.MainActivity
import com.deepy.pet.R
import com.deepy.pet.data.ImportError
import com.deepy.pet.data.ImportResult
import com.deepy.pet.data.PetEntry
import com.deepy.pet.data.PetImporter
import com.deepy.pet.data.PetLibrary
import com.deepy.pet.data.PetMigration
import com.deepy.pet.data.PetPrefs
import com.deepy.pet.overlay.McpStatus
import com.deepy.pet.overlay.PetOverlayService
import com.deepy.pet.pet.PetSize
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Standalone pet settings page: total switch, live preview, pet grid, size and interaction. */
class PetSettingsView(private val activity: MainActivity) : ScrollView(activity) {
    private companion object {
        val PRESET_KEYS = listOf("small", "medium", "large")
        val LOADER = Executors.newSingleThreadExecutor { r ->
            Thread(r, "pet-settings-io").apply { isDaemon = true }
        }
    }

    private val prefs = PetPrefs(activity)
    private val palette = Ui.palette(activity)
    private val content = LinearLayout(activity)
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private fun dp(v: Float): Int = Ui.dp(activity, v)

    private lateinit var totalRow: LinearLayout
    private lateinit var totalSubtitle: TextView
    private lateinit var restoreAction: TextView
    private lateinit var overlaySwitch: SwitchCompat
    private lateinit var mainPreview: PetPreviewView
    private lateinit var nameView: TextView
    private lateinit var previewError: LinearLayout
    private lateinit var petHeader: LinearLayout
    private lateinit var importAction: LinearLayout
    private lateinit var importLabel: TextView
    private lateinit var picker: PetPickerView
    private lateinit var sizeSeg: SegmentView
    private lateinit var customPanel: LinearLayout
    private lateinit var customLabel: TextView
    private lateinit var customValue: TextView
    private lateinit var customSeek: SeekBar
    private lateinit var quietSwitch: SwitchCompat
    private lateinit var fadeSwitch: SwitchCompat
    private lateinit var autoTuckSwitch: SwitchCompat
    private lateinit var roamSwitch: SwitchCompat
    private lateinit var agentRow: Ui.Row
    private lateinit var agentSwitch: SwitchCompat
    private lateinit var agentInfo: LinearLayout
    private lateinit var agentLan: TextView

    private var updating = false
    private var importing = false
    private var draftDp: Float? = null
    private var entries: List<PetEntry> = emptyList()
    private var petsGen = 0

    private var skipEnsureOnResume = false
    private var barsLeft = 0
    private var barsRight = 0
    private var barsTop = 0
    private var barsBottom = 0

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        background = Ui.rounded(activity, palette.bg, 0f)
        content.orientation = LinearLayout.VERTICAL
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buildUi()
        showCurrentName(prefs.packId)
        mainPreview.setPet(prefs.packId, prefs.sizeKey)
        reloadPetsAsync()
        refreshUi()
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            barsLeft = bars.left
            barsRight = bars.right
            barsTop = bars.top
            barsBottom = bars.bottom
            applyContentPadding()
            insets
        }
        ViewCompat.requestApplyInsets(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyContentPadding()
    }

    /** Keeps the content column at most 600dp wide, centred within the safe area. */
    private fun applyContentPadding() {
        val width = if (width > 0) width else resources.displayMetrics.widthPixels
        val available = (width - barsLeft - barsRight).coerceAtLeast(0)
        val maxContent = dp(600f)
        val base = dp(20f)
        val side = maxOf(base, (available - maxContent) / 2)
        content.setPadding(
            barsLeft + side,
            barsTop + dp(16f),
            barsRight + side,
            barsBottom + dp(40f),
        )
    }

    // ---- construction ---------------------------------------------------------------------------

    private fun lp(topDp: Float = 0f, bottomDp: Float = 0f): LinearLayout.LayoutParams =
        Ui.marginParams(dp(topDp), dp(bottomDp))

    private fun buildUi() {
        val title = Ui.textView(
            activity,
            activity.getString(R.string.title_pets),
            26f,
            palette.ink,
            weight = 600,
        )
        content.addView(title, lp(bottomDp = 8f))
        buildTotalSwitch()
        buildPreview()
        buildPetSection()
        buildSizeSection()
        buildInteractionSection()
        buildAgentSection()
    }

    private fun buildTotalSwitch() {
        val card = Ui.Card(activity, palette)
        totalRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64f)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener { onTotalSwitchClick() }
        }
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val heading = Ui.textView(activity, activity.getString(R.string.show_pet), 16f, palette.ink)
        texts.addView(heading, lp())
        val subRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(3f) }
        }
        totalSubtitle = Ui.textView(activity, "", 13f, palette.muted).apply {
            gravity = Gravity.CENTER_VERTICAL
            setLineSpacing(dp(2f).toFloat(), 1.15f)
        }
        subRow.addView(
            totalSubtitle,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        restoreAction = Ui.textView(
            activity,
            activity.getString(R.string.restore),
            13f,
            palette.accent,
            bold = true,
        ).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48f)
            minimumWidth = dp(48f)
            setPadding(dp(8f), 0, dp(2f), 0)
            visibility = View.GONE
            setOnClickListener { onRestoreClick() }
        }
        subRow.addView(
            restoreAction,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(4f) },
        )
        texts.addView(subRow)
        totalRow.addView(texts)
        overlaySwitch = Ui.switchCompat(activity, palette, false).apply {
            contentDescription = activity.getString(R.string.show_pet)
            setOnClickListener { onTotalSwitchClick() }
        }
        totalRow.addView(
            overlaySwitch,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(12f) },
        )
        card.addView(totalRow)
        content.addView(card, lp())
    }

    private fun buildPreview() {
        val block = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        mainPreview = PetPreviewView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(132f),
            )
            onLoadState = { ok -> setPreviewError(!ok) }
        }
        block.addView(mainPreview)
        nameView = Ui.textView(activity, "", 13f, palette.muted, weight = 600).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6f) }
        }
        block.addView(nameView)

        previewError = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(2f) }
        }
        val errorText = Ui.textView(
            activity,
            activity.getString(R.string.pet_preview_loading_failed),
            13f,
            palette.danger,
        )
        previewError.addView(errorText)
        val restoreDefault = Ui.textView(
            activity,
            activity.getString(R.string.restore_default_pet),
            13f,
            palette.accent,
            bold = true,
        ).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(48f)
            minimumWidth = dp(48f)
            setPadding(dp(8f), 0, dp(8f), 0)
            setOnClickListener { restoreDefaultPet() }
        }
        previewError.addView(restoreDefault)
        block.addView(previewError)
        content.addView(block, lp(topDp = 4f))
    }

    private fun buildPetSection() {
        petHeader = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48f)
        }
        val heading = Ui.sectionTitle(activity, palette, activity.getString(R.string.section_pets))
        petHeader.addView(
            heading,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        importAction = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48f)
            minimumWidth = dp(48f)
            setPadding(dp(8f), 0, dp(4f), 0)
            isClickable = true
            isFocusable = true
            contentDescription = activity.getString(R.string.a11y_import_pet)
            setOnClickListener { if (!importing) activity.openPetZip() }
        }
        val icon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_add)
            setColorFilter(palette.accent, PorterDuff.Mode.SRC_IN)
            layoutParams = LinearLayout.LayoutParams(dp(18f), dp(18f))
        }
        importAction.addView(icon)
        importLabel = Ui.textView(
            activity,
            activity.getString(R.string.import_pet),
            14f,
            palette.accent,
            bold = true,
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(4f) }
        }
        importAction.addView(importLabel)
        petHeader.addView(importAction)
        content.addView(petHeader, lp(topDp = 24f, bottomDp = 4f))

        picker = PetPickerView(
            activity,
            palette,
            onSelect = { id -> selectPet(id) },
            onDelete = { entry -> confirmDelete(entry) },
        )
        content.addView(picker, lp(bottomDp = 4f))
    }

    private fun buildSizeSection() {
        content.addView(
            Ui.sectionTitle(activity, palette, activity.getString(R.string.pet_size)),
            lp(topDp = 24f, bottomDp = 10f),
        )
        val card = Ui.Card(activity, palette).apply {
            val pad = dp(16f)
            setPadding(pad, pad, pad, pad)
        }
        sizeSeg = SegmentView(
            activity,
            listOf(
                activity.getString(R.string.size_small),
                activity.getString(R.string.size_medium),
                activity.getString(R.string.size_large),
                activity.getString(R.string.size_custom),
            ),
            initialSizeIndex(),
            palette,
        ) { index -> onSizeSegment(index) }
        card.addView(sizeSeg)

        customPanel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (PetSize.customDp(prefs.sizeKey) != null) View.VISIBLE else View.GONE
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12f) }
        }
        customLabel = Ui.textView(
            activity,
            activity.getString(R.string.custom_size),
            14f,
            palette.muted,
        )
        header.addView(
            customLabel,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        customValue = Ui.textView(
            activity,
            activity.getString(R.string.custom_size_value, rememberedCustomDp()),
            14f,
            palette.accent,
            bold = true,
        ).apply {
            gravity = Gravity.END
            setSingleLine(true)
        }
        header.addView(customValue)
        customPanel.addView(header)

        customSeek = SeekBar(activity).apply {
            max = (PetSize.CUSTOM_MAX - PetSize.CUSTOM_MIN).toInt()
            progress = (rememberedCustomDp() - PetSize.CUSTOM_MIN.toInt())
                .coerceIn(0, max)
            contentDescription = activity.getString(R.string.custom_size)
            progressTintList = ColorStateList.valueOf(palette.accent)
            thumbTintList = ColorStateList.valueOf(palette.accent)
            progressBackgroundTintList = ColorStateList.valueOf(palette.track)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(2f) }
        }
        customPanel.addView(customSeek)
        customSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val dp = PetSize.CUSTOM_MIN.toInt() + progress
                draftDp = dp.toFloat()
                customValue.text = activity.getString(R.string.custom_size_value, dp)
                mainPreview.setDraftDp(dp.toFloat())
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                commitDraftSize()
            }
        })
        card.addView(customPanel)
        content.addView(card, lp())
    }

    private fun buildInteractionSection() {
        content.addView(
            Ui.sectionTitle(activity, palette, activity.getString(R.string.section_interaction)),
            lp(topDp = 24f, bottomDp = 10f),
        )
        val card = Ui.Card(activity, palette)

        val quietRow = interactionRow(
            R.string.quiet_mode,
            R.string.quiet_subtitle,
            prefs.quiet,
        ) { checked ->
            prefs.quiet = checked
            PetOverlayService.refresh(activity)
        }
        quietSwitch = quietRow.second
        card.addView(quietRow.first)
        card.addView(Ui.divider(activity, palette))

        val fadeRow = interactionRow(
            R.string.fade_idle,
            R.string.fade_idle_hint,
            prefs.fade,
        ) { checked ->
            prefs.fade = checked
            PetOverlayService.refresh(activity)
        }
        fadeSwitch = fadeRow.second
        card.addView(fadeRow.first)
        card.addView(Ui.divider(activity, palette))

        val tuckRow = interactionRow(
            R.string.auto_tuck,
            R.string.auto_tuck_hint,
            prefs.autoTuck,
        ) { checked ->
            prefs.autoTuck = checked
            PetOverlayService.refresh(activity)
        }
        autoTuckSwitch = tuckRow.second
        card.addView(tuckRow.first)
        card.addView(Ui.divider(activity, palette))

        val roamRow = interactionRow(
            R.string.roam_hop,
            R.string.roam_hop_hint,
            prefs.roamEnabled,
        ) { checked ->
            prefs.roamEnabled = checked
            PetOverlayService.refresh(activity)
        }
        roamSwitch = roamRow.second
        card.addView(roamRow.first)
        content.addView(card, lp())
    }

    private fun buildAgentSection() {
        content.addView(
            Ui.sectionTitle(activity, palette, activity.getString(R.string.mcp_title)),
            lp(topDp = 24f, bottomDp = 10f),
        )
        val card = Ui.Card(activity, palette)
        val (row, sw) = interactionRow(
            R.string.mcp_toggle,
            R.string.mcp_off_subtitle,
            prefs.agentEnabled,
        ) { checked ->
            prefs.agentEnabled = checked
            PetOverlayService.refreshMcp(activity)
            refreshMcpUi()
            postDelayed({ refreshMcpUi() }, 350)
        }
        agentRow = row
        agentSwitch = sw
        card.addView(row)

        agentInfo = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2f), 0, dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        agentLan = Ui.textView(activity, "", 12.5f, palette.muted).apply {
            setTextIsSelectable(true)
            setLineSpacing(dp(2f).toFloat(), 1.15f)
        }
        agentInfo.addView(
            agentLan,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        val usb = Ui.textView(
            activity,
            activity.getString(R.string.mcp_connect_usb),
            12.5f,
            palette.muted,
        ).apply {
            setTextIsSelectable(true)
            setLineSpacing(dp(2f).toFloat(), 1.15f)
        }
        agentInfo.addView(
            usb,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6f) },
        )
        card.addView(agentInfo)
        content.addView(card, lp())
    }

    private fun interactionRow(
        titleRes: Int,
        subtitleRes: Int,
        initial: Boolean,
        onChanged: (Boolean) -> Unit,
    ): Pair<Ui.Row, SwitchCompat> {
        val sw = Ui.switchCompat(activity, palette, initial)
        val row = Ui.Row(
            activity,
            palette,
            activity.getString(titleRes),
            activity.getString(subtitleRes),
            sw,
        )
        row.isClickable = true
        row.setOnClickListener { sw.toggle() }
        sw.setOnCheckedChangeListener { _, checked ->
            if (updating) return@setOnCheckedChangeListener
            onChanged(checked)
        }
        return row to sw
    }

    // ---- state & refresh ------------------------------------------------------------------------

    fun onResume() {
        if (prefs.pendingEnable) {
            resolvePendingPermission()
        } else if (prefs.overlayEnabled && Settings.canDrawOverlays(activity) && !skipEnsureOnResume) {
            PetOverlayService.start(activity)
        }
        skipEnsureOnResume = false
        refreshUi()
        postDelayed({ refreshMcpUi() }, 350)
    }

    /** Called after returning from the system overlay-permission page. */
    fun onOverlayPermissionResult() {
        if (resolvePendingPermission()) skipEnsureOnResume = true
        refreshUi()
    }

    fun onNotificationPermissionResult() = Unit

    /** Resolves the persisted enable request once; returns true when it started the service. */
    private fun resolvePendingPermission(): Boolean {
        if (!prefs.pendingEnable) return false
        prefs.pendingEnable = false
        if (Settings.canDrawOverlays(activity)) {
            prefs.overlayEnabled = true
            activity.requestNotificationPermissionIfNeeded()
            PetOverlayService.start(activity)
            return true
        }
        prefs.overlayEnabled = false
        return false
    }

    fun refreshUi() {
        val now = System.currentTimeMillis()
        val canDraw = Settings.canDrawOverlays(activity)
        val enabled = prefs.overlayEnabled
        val hidden = enabled && canDraw && prefs.hiddenAt(now)

        val checked: Boolean
        val subtitle: String
        when {
            !canDraw && enabled -> {
                checked = false
                subtitle = activity.getString(R.string.show_pet_sub_revoked)
            }
            !canDraw -> {
                checked = false
                subtitle = activity.getString(R.string.show_pet_sub_permission)
            }
            !enabled -> {
                checked = false
                subtitle = activity.getString(R.string.show_pet_sub_off)
            }
            hidden -> {
                checked = true
                val time = timeFormat.format(Date(prefs.hiddenUntil))
                subtitle = if (prefs.hiddenUntil >= PetPrefs.nextMidnight(now)) {
                    activity.getString(R.string.show_pet_sub_hidden_tomorrow, time)
                } else {
                    activity.getString(R.string.show_pet_sub_hidden_today, time)
                }
            }
            else -> {
                checked = true
                subtitle = activity.getString(R.string.show_pet_sub_on)
            }
        }
        setSwitchChecked(overlaySwitch, checked)
        totalSubtitle.text = subtitle
        restoreAction.visibility = if (hidden) View.VISIBLE else View.GONE

        setSwitchChecked(quietSwitch, prefs.quiet)
        setSwitchChecked(fadeSwitch, prefs.fade)
        setSwitchChecked(autoTuckSwitch, prefs.autoTuck)
        setSwitchChecked(roamSwitch, prefs.roamEnabled)
        sizeSeg.select(initialSizeIndex())
        refreshMcpUi()
    }
    private fun refreshMcpUi() {
        val enabled = prefs.agentEnabled
        setSwitchChecked(agentSwitch, enabled)
        val status = PetOverlayService.mcpStatus()
        val canDraw = Settings.canDrawOverlays(activity)
        val needsPet = !prefs.overlayEnabled || !canDraw
        val subtitle = when {
            !enabled -> activity.getString(R.string.mcp_off_subtitle)
            needsPet -> activity.getString(R.string.mcp_needs_pet)
            status is McpStatus.Running -> activity.getString(R.string.mcp_running, status.port)
            status is McpStatus.Failed -> status.reason
            else -> activity.getString(R.string.mcp_starting)
        }
        agentRow.setSubtitle(subtitle)
        agentInfo.visibility = if (enabled) View.VISIBLE else View.GONE
        if (enabled) {
            val host = localIpv4Address() ?: "手机IP"
            agentLan.text = activity.getString(R.string.mcp_connect_lan, host)
        }
    }

    private fun localIpv4Address(): String? {
        return try {
            var fallback: String? = null
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (networkInterface in interfaces) {
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                for (address in networkInterface.inetAddresses) {
                    if (address !is Inet4Address || address.isLoopbackAddress) continue
                    val host = address.hostAddress ?: continue
                    if (address.isSiteLocalAddress) return host
                    if (fallback == null) fallback = host
                }
            }
            fallback
        } catch (e: Exception) {
            null
        }
    }


    private fun setSwitchChecked(switch: SwitchCompat, checked: Boolean) {
        if (switch.isChecked == checked) return
        updating = true
        switch.isChecked = checked
        updating = false
    }

    private fun onTotalSwitchClick() {
        val canDraw = Settings.canDrawOverlays(activity)
        if (prefs.overlayEnabled && canDraw) {
            prefs.overlayEnabled = false
            prefs.pendingEnable = false
            prefs.unhide()
            PetOverlayService.stop(activity)
            refreshUi()
            return
        }
        if (canDraw) {
            prefs.pendingEnable = false
            prefs.overlayEnabled = true
            activity.requestNotificationPermissionIfNeeded()
            PetOverlayService.start(activity)
            refreshUi()
            postDelayed({ refreshMcpUi() }, 350)
        } else {
            prefs.pendingEnable = true
            overlaySwitch.isChecked = false
            activity.requestOverlayPermission()
        }
    }

    private fun onRestoreClick() {
        prefs.unhide()
        PetOverlayService.refresh(activity)
        refreshUi()
    }

    private fun initialSizeIndex(): Int = when {
        PetSize.customDp(prefs.sizeKey) != null -> 3
        prefs.sizeKey == "small" -> 0
        prefs.sizeKey == "large" -> 2
        else -> 1
    }

    private fun rememberedCustomDp(): Int {
        val value = PetSize.rememberedCustomDp(prefs.sizeKey, prefs.customDp)
        return value.roundToInt().coerceIn(PetSize.CUSTOM_MIN.toInt(), PetSize.CUSTOM_MAX.toInt())
    }

    private fun onSizeSegment(index: Int) {
        if (index in PRESET_KEYS.indices) {
            val key = PRESET_KEYS[index]
            customPanel.visibility = View.GONE
            draftDp = null
            if (prefs.sizeKey == key) return
            prefs.sizeKey = key
            mainPreview.setPet(prefs.packId, key)
            PetOverlayService.refresh(activity)
            return
        }
        val sizeDp = rememberedCustomDp()
        val key = "custom:$sizeDp"
        customPanel.visibility = View.VISIBLE
        draftDp = null
        customValue.text = activity.getString(R.string.custom_size_value, sizeDp)
        customSeek.progress = sizeDp - PetSize.CUSTOM_MIN.toInt()
        if (prefs.sizeKey == key) return
        prefs.sizeKey = key
        prefs.customDp = sizeDp.toFloat()
        mainPreview.setPet(prefs.packId, key)
        PetOverlayService.refresh(activity)
    }

    private fun commitDraftSize() {
        val sizeDp = (draftDp ?: rememberedCustomDp().toFloat()).roundToInt()
            .coerceIn(PetSize.CUSTOM_MIN.toInt(), PetSize.CUSTOM_MAX.toInt())
        draftDp = null
        val key = "custom:$sizeDp"
        val changed = prefs.sizeKey != key
        prefs.sizeKey = key
        prefs.customDp = sizeDp.toFloat()
        customValue.text = activity.getString(R.string.custom_size_value, sizeDp)
        if (changed) {
            mainPreview.setPet(prefs.packId, key)
        } else {
            mainPreview.setDraftDp(null)
        }
        PetOverlayService.refresh(activity)
    }

    // ---- preview --------------------------------------------------------------------------------

    private fun showCurrentName(id: String, name: String? = null) {
        val resolved = name
            ?: entries.firstOrNull { it.id == id }?.name
            ?: PetLibrary.nameFor(activity, id)
        nameView.text = resolved
    }

    private fun setPreviewError(failed: Boolean) {
        previewError.visibility = if (failed) View.VISIBLE else View.GONE
    }

    private fun restoreDefaultPet() {
        val target = PetMigration.DEFAULT_PACK
        if (prefs.packId != target) {
            prefs.packId = target
            prefs.hasSeenWelcome = false
        }
        draftDp = null
        setPreviewError(false)
        showCurrentName(target)
        picker.setSelected(target)
        mainPreview.setPet(target, prefs.sizeKey, forceReload = true)
        PetOverlayService.refresh(activity, reloadPack = true)
    }

    // ---- pets -----------------------------------------------------------------------------------

    private fun reloadPetsAsync(
        selectId: String? = null,
        forceIds: Set<String> = emptySet(),
    ) {
        val gen = ++petsGen
        val appContext = activity.applicationContext
        LOADER.execute {
            val list = try {
                PetLibrary.list(appContext)
            } catch (_: Exception) {
                emptyList()
            }
            activity.runOnUiThread {
                if (gen != petsGen) return@runOnUiThread
                entries = list
                var current = selectId ?: prefs.packId
                if (current.isBlank()) current = PetMigration.DEFAULT_PACK
                val changed = current != prefs.packId
                if (changed) {
                    prefs.packId = current
                    prefs.hasSeenWelcome = false
                    draftDp = null
                    setPreviewError(false)
                    mainPreview.setPet(current, prefs.sizeKey, forceReload = true)
                    PetOverlayService.refresh(activity, reloadPack = true)
                }
                picker.setEntries(list, current, forceIds)
                showCurrentName(current)
            }
        }
    }

    private fun selectPet(id: String) {
        if (prefs.packId == id) {
            picker.setSelected(id)
            return
        }
        prefs.packId = id
        prefs.hasSeenWelcome = false
        draftDp = null
        setPreviewError(false)
        picker.setSelected(id)
        showCurrentName(id)
        mainPreview.setPet(id, prefs.sizeKey)
        PetOverlayService.refresh(activity)
    }

    private fun confirmDelete(entry: PetEntry) {
        if (entry.builtin) return
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.delete_imported_title, entry.name))
            .setMessage(R.string.delete_imported_message)
            .setPositiveButton(R.string.delete) { _, _ ->
                if (PetLibrary.deleteImported(activity, entry.id)) {
                    val wasSelected = prefs.packId == entry.id
                    if (wasSelected) {
                        prefs.packId = PetMigration.DEFAULT_PACK
                        prefs.hasSeenWelcome = false
                        draftDp = null
                        setPreviewError(false)
                        showCurrentName(PetMigration.DEFAULT_PACK)
                        mainPreview.setPet(
                            PetMigration.DEFAULT_PACK,
                            prefs.sizeKey,
                            forceReload = true,
                        )
                        PetOverlayService.refresh(activity, reloadPack = true)
                    }
                    reloadPetsAsync(
                        selectId = if (wasSelected) PetMigration.DEFAULT_PACK else null,
                    )
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun importFromUri(uri: Uri) {
        if (importing) return
        importing = true
        updateImportUi()
        LOADER.execute {
            val result = try {
                val input = activity.contentResolver.openInputStream(uri)
                if (input == null) {
                    ImportResult.Failed(ImportError.Storage())
                } else {
                    PetImporter.import(activity, input)
                }
            } catch (_: Exception) {
                ImportResult.Failed(ImportError.Storage())
            }
            activity.runOnUiThread { onImportResult(result) }
        }
    }

    private fun updateImportUi() {
        importAction.isEnabled = !importing
        importAction.isClickable = !importing
        importAction.alpha = if (importing) 0.4f else 1f
        importLabel.alpha = if (importing) 0.4f else 1f
    }

    private fun onImportResult(result: ImportResult) {
        importing = false
        updateImportUi()
        when (result) {
            is ImportResult.Done -> {
                val previousId = prefs.packId
                val activeReplaced = result.replaced && previousId == result.entry.id
                prefs.packId = result.entry.id
                prefs.hasSeenWelcome = false
                draftDp = null
                setPreviewError(false)
                showCurrentName(result.entry.id, result.entry.name)
                mainPreview.setPet(
                    result.entry.id,
                    prefs.sizeKey,
                    forceReload = activeReplaced,
                )
                reloadPetsAsync(
                    selectId = result.entry.id,
                    forceIds = if (result.replaced) setOf(result.entry.id) else emptySet(),
                )
                PetOverlayService.refresh(activity, reloadPack = activeReplaced)
                val msg = activity.getString(
                    if (result.replaced) R.string.import_replaced else R.string.import_done,
                    result.entry.name,
                )
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
            }
            is ImportResult.Failed -> {
                Toast.makeText(activity, importErrorText(result.error), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun importErrorText(e: ImportError): String = when (e) {
        is ImportError.NotZip -> activity.getString(R.string.import_not_zip)
        is ImportError.NoPack -> activity.getString(R.string.import_no_pack)
        is ImportError.BadPack -> activity.getString(R.string.import_bad_pack, e.detail)
        is ImportError.MissingSheet -> activity.getString(R.string.import_missing_sheet, e.name)
        is ImportError.BadSheet -> activity.getString(R.string.import_bad_sheet, e.name)
        is ImportError.TooLarge -> activity.getString(R.string.import_too_large)
        is ImportError.Storage -> activity.getString(R.string.import_storage)
    }

    fun scrollToPicker() {
        post {
            val y = (petHeader.top - barsTop - dp(8f)).coerceAtLeast(0)
            smoothScrollTo(0, y)
        }
    }

    fun scrollToTop() {
        post { smoothScrollTo(0, 0) }
    }
}
