package com.deepy.pet.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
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
import com.deepy.pet.data.PetPrefs
import com.deepy.pet.overlay.PetOverlayService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** The full "宠物" settings page, modelled on dsh-go's Flutter pet settings. */
class PetSettingsView(private val activity: MainActivity) : ScrollView(activity) {
    private val prefs = PetPrefs(activity)
    private val palette = Ui.palette(activity)
    private val content = LinearLayout(activity)

    private lateinit var pickerCard: Ui.Card
    private lateinit var picker: PetPickerView
    private lateinit var sizeSeg: SegmentView
    private lateinit var customPanel: LinearLayout
    private lateinit var customLabel: TextView
    private lateinit var customSeek: SeekBar
    private lateinit var quietSwitch: SwitchCompat
    private lateinit var hiddenCard: Ui.Card
    private lateinit var hiddenRow: Ui.Row
    private lateinit var overlaySwitch: SwitchCompat
    private lateinit var overlayRow: Ui.Row
    private lateinit var whenSeg: SegmentView
    private lateinit var fadeSwitch: SwitchCompat
    private lateinit var autoTuckSwitch: SwitchCompat
    private lateinit var hiddenTodayRow: Ui.Row

    private var updating = false
    private var pendingEnable = false
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        background = Ui.pageBackground(palette.bgTop, palette.bgBottom)
        content.orientation = LinearLayout.VERTICAL
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buildUi()
        reloadPets()
        refreshUi()
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.setPadding(
                Ui.dp(activity, 16f),
                Ui.dp(activity, 12f) + bars.top,
                Ui.dp(activity, 16f),
                Ui.dp(activity, 36f) + bars.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(this)
    }

    // ---- construction ---------------------------------------------------------------------------

    private fun lp(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = top
            bottomMargin = bottom
        }

    private fun buildUi() {
        content.addView(Ui.spacer(activity, 10f))
        val title = Ui.textView(activity, activity.getString(R.string.title_pets), 28f, palette.ink, bold = true)
        content.addView(title, lp(bottom = Ui.dp(activity, 16f)))

        // --- pet picker card ---
        pickerCard = Ui.Card(activity, palette)
        picker = PetPickerView(
            activity,
            palette,
            onSelect = { id -> selectPet(id) },
            onImport = { activity.openPetZip() },
            onDelete = { entry -> confirmDelete(entry) },
        )
        pickerCard.addView(picker)
        val source = Ui.textView(activity, activity.getString(R.string.pet_source), 12f, palette.faint)
        pickerCard.addView(source, lp(top = Ui.dp(activity, 6f), bottom = Ui.dp(activity, 4f)))
        val hint = Ui.textView(activity, activity.getString(R.string.pet_import_hint), 12f, palette.faint).apply {
            setLineSpacing(0f, 1.35f)
        }
        pickerCard.addView(hint, lp(top = Ui.dp(activity, 4f)))
        content.addView(pickerCard)

        // --- size card ---
        val sizeCard = Ui.Card(activity, palette)
        val sizeTitle = Ui.textView(activity, activity.getString(R.string.pet_size), 15.5f, palette.ink, bold = true)
        sizeCard.addView(sizeTitle, lp(bottom = Ui.dp(activity, 10f)))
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
        sizeCard.addView(sizeSeg)
        customPanel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (prefs.sizeKey.startsWith("custom:")) View.VISIBLE else View.GONE
        }
        customLabel = Ui.textView(activity, customText(prefs.petSizeDp()), 13.5f, palette.muted)
        customPanel.addView(customLabel, lp(top = Ui.dp(activity, 12f), bottom = Ui.dp(activity, 2f)))
        customSeek = SeekBar(activity).apply {
            max = (PetSizeHook.CUSTOM_MAX - PetSizeHook.CUSTOM_MIN).toInt()
            progress = (prefs.petSizeDp() - PetSizeHook.CUSTOM_MIN).roundToInt().coerceIn(0, max)
        }
        customPanel.addView(customSeek)
        sizeCard.addView(customPanel)
        customSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val dp = PetSizeHook.CUSTOM_MIN.toInt() + progress
                customLabel.text = customText(dp.toFloat())
                prefs.sizeKey = "custom:$dp"
                picker.setSizeKey(prefs.sizeKey)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                PetOverlayService.refresh(activity)
            }
        })
        content.addView(sizeCard)

        // --- quiet card ---
        val quietCard = Ui.Card(activity, palette)
        quietSwitch = Ui.switchCompat(activity, palette, prefs.quiet)
        val quietRow = Ui.Row(
            activity, palette,
            activity.getString(R.string.quiet_mode),
            activity.getString(R.string.quiet_subtitle),
            quietSwitch,
        )
        quietCard.addView(quietRow)
        quietSwitch.setOnCheckedChangeListener { _, checked ->
            if (updating) return@setOnCheckedChangeListener
            prefs.quiet = checked
            PetOverlayService.refresh(activity)
        }
        content.addView(quietCard)

        // --- hidden state (only while hidden) ---
        hiddenCard = Ui.Card(activity, palette)
        hiddenRow = Ui.Row(activity, palette, activity.getString(R.string.show_now), "", null)
        hiddenRow.setOnClickListener {
            prefs.unhide()
            PetOverlayService.refresh(activity)
            refreshUi()
        }
        hiddenCard.addView(hiddenRow)
        content.addView(hiddenCard)

        // --- App 外显示 ---
        content.addView(Ui.sectionLabel(activity, palette, activity.getString(R.string.section_outside)))
        val outsideCard = Ui.Card(activity, palette)
        overlaySwitch = Ui.switchCompat(activity, palette, false)
        overlayRow = Ui.Row(
            activity, palette,
            activity.getString(R.string.outside_app),
            "",
            overlaySwitch,
        )
        outsideCard.addView(overlayRow)
        overlaySwitch.setOnCheckedChangeListener { _, checked ->
            if (updating) return@setOnCheckedChangeListener
            onOverlayToggle(checked)
        }
        outsideCard.addView(Ui.divider(activity, palette))

        val whenTitle = Ui.textView(activity, activity.getString(R.string.display_when), 15.5f, palette.ink)
        outsideCard.addView(whenTitle, lp(top = Ui.dp(activity, 10f), bottom = Ui.dp(activity, 8f)))
        whenSeg = SegmentView(
            activity,
            listOf(activity.getString(R.string.when_active), activity.getString(R.string.always_show)),
            if (prefs.alwaysShow) 1 else 0,
            palette,
        ) { index ->
            prefs.alwaysShow = index == 1
            PetOverlayService.refresh(activity)
        }
        outsideCard.addView(whenSeg, lp(bottom = Ui.dp(activity, 4f)))
        outsideCard.addView(Ui.divider(activity, palette))

        fadeSwitch = Ui.switchCompat(activity, palette, prefs.fade)
        val fadeRow = Ui.Row(
            activity, palette,
            activity.getString(R.string.fade_idle),
            activity.getString(R.string.fade_idle_hint),
            fadeSwitch,
        )
        outsideCard.addView(fadeRow)
        fadeSwitch.setOnCheckedChangeListener { _, checked ->
            if (updating) return@setOnCheckedChangeListener
            prefs.fade = checked
            PetOverlayService.refresh(activity)
        }
        outsideCard.addView(Ui.divider(activity, palette))

        autoTuckSwitch = Ui.switchCompat(activity, palette, prefs.autoTuck)
        val autoTuckRow = Ui.Row(
            activity, palette,
            activity.getString(R.string.auto_tuck),
            activity.getString(R.string.auto_tuck_hint),
            autoTuckSwitch,
        )
        outsideCard.addView(autoTuckRow)
        autoTuckSwitch.setOnCheckedChangeListener { _, checked ->
            if (updating) return@setOnCheckedChangeListener
            prefs.autoTuck = checked
            PetOverlayService.refresh(activity)
        }

        val restore = Ui.textView(activity, activity.getString(R.string.restore), 14f, palette.accent, bold = true).apply {
            setPadding(Ui.dp(activity, 10f), Ui.dp(activity, 8f), Ui.dp(activity, 4f), Ui.dp(activity, 8f))
            setOnClickListener {
                prefs.unhide()
                PetOverlayService.refresh(activity)
                refreshUi()
            }
        }
        hiddenTodayRow = Ui.Row(
            activity, palette,
            activity.getString(R.string.hidden_today),
            null,
            restore,
        )
        outsideCard.addView(hiddenTodayRow)
        content.addView(outsideCard)
    }

    // ---- state & refresh ------------------------------------------------------------------------

    fun onResume() {
        val authorized = Settings.canDrawOverlays(activity)
        if (pendingEnable) {
            pendingEnable = false
            if (authorized) {
                prefs.overlayEnabled = true
                activity.requestNotificationPermissionIfNeeded()
                PetOverlayService.start(activity)
            } else {
                prefs.overlayEnabled = false
            }
        }
        if (prefs.overlayEnabled && authorized) {
            PetOverlayService.start(activity)
        }
        refreshUi()
    }

    fun refreshUi() {
        val now = System.currentTimeMillis()
        val hidden = prefs.hiddenAt(now)
        hiddenCard.visibility = if (hidden) View.VISIBLE else View.GONE
        if (hidden) {
            hiddenRow.setSubtitle(activity.getString(R.string.hidden_until, timeFormat.format(Date(prefs.hiddenUntil))))
        }
        hiddenTodayRow.visibility = if (hidden) View.VISIBLE else View.GONE

        val canDraw = Settings.canDrawOverlays(activity)
        setSwitchChecked(overlaySwitch, prefs.overlayEnabled && canDraw)
        overlayRow.setSubtitle(if (!canDraw) activity.getString(R.string.not_authorized) else null)
        if (!canDraw) {
            overlayRow.isClickable = true
            overlayRow.setOnClickListener { activity.requestOverlayPermission() }
        } else {
            overlayRow.isClickable = false
            overlayRow.setOnClickListener(null)
        }
        setSwitchChecked(quietSwitch, prefs.quiet)
        setSwitchChecked(fadeSwitch, prefs.fade)
        setSwitchChecked(autoTuckSwitch, prefs.autoTuck)
        whenSeg.select(if (prefs.alwaysShow) 1 else 0)
    }

    private fun setSwitchChecked(switch: SwitchCompat, checked: Boolean) {
        if (switch.isChecked == checked) return
        updating = true
        switch.isChecked = checked
        updating = false
    }

    private fun initialSizeIndex(): Int = when (prefs.sizeKey) {
        "small" -> 0
        "large" -> 2
        "medium" -> 1
        else -> if (prefs.sizeKey.startsWith("custom:")) 3 else 1
    }

    private fun customText(dp: Float): String = "自定义大小  ${dp.roundToInt()} dp"

    private fun onSizeSegment(index: Int) {
        if (index < 3) {
            val key = listOf("small", "medium", "large")[index]
            prefs.sizeKey = key
            customPanel.visibility = View.GONE
            picker.setSizeKey(key)
            PetOverlayService.refresh(activity)
        } else {
            val dp = prefs.petSizeDp().roundToInt()
                .coerceIn(PetSizeHook.CUSTOM_MIN.toInt(), PetSizeHook.CUSTOM_MAX.toInt())
            customPanel.visibility = View.VISIBLE
            customLabel.text = customText(dp.toFloat())
            customSeek.progress = dp - PetSizeHook.CUSTOM_MIN.toInt()
            prefs.sizeKey = "custom:$dp"
            picker.setSizeKey(prefs.sizeKey)
            PetOverlayService.refresh(activity)
        }
    }

    private fun onOverlayToggle(checked: Boolean) {
        if (updating) return
        if (!checked) {
            prefs.overlayEnabled = false
            pendingEnable = false
            PetOverlayService.stop(activity)
            refreshUi()
            return
        }
        if (Settings.canDrawOverlays(activity)) {
            pendingEnable = false
            prefs.overlayEnabled = true
            activity.requestNotificationPermissionIfNeeded()
            PetOverlayService.start(activity)
        } else {
            pendingEnable = true
            setSwitchChecked(overlaySwitch, false)
            activity.requestOverlayPermission()
        }
        refreshUi()
    }

    // ---- pets ------------------------------------------------------------------------------------

    private fun reloadPets(selectId: String? = null) {
        val entries = PetLibrary.list(activity)
        var current = selectId ?: prefs.packId
        if (current != "none" && entries.none { it.id == current }) {
            current = "deepy-whale"
        }
        if (current != prefs.packId) prefs.packId = current
        picker.setEntries(entries, current, prefs.sizeKey)
    }

    private fun selectPet(id: String) {
        if (prefs.packId == id) return
        prefs.packId = id
        prefs.hasSeenWelcome = false
        picker.setSelected(id)
        PetOverlayService.refresh(activity)
    }

    private fun confirmDelete(entry: PetEntry) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.delete_imported_title, entry.name))
            .setMessage(R.string.delete_imported_message)
            .setPositiveButton(R.string.delete) { _, _ ->
                if (PetLibrary.deleteImported(activity, entry.id)) {
                    if (prefs.packId == entry.id) prefs.packId = "deepy-whale"
                    reloadPets()
                    PetOverlayService.refresh(activity)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun importFromUri(uri: Uri) {
        Thread({
            val result = try {
                val input = activity.contentResolver.openInputStream(uri)
                if (input == null) ImportResult.Failed(ImportError.Storage())
                else PetImporter.import(activity, input)
            } catch (_: Exception) {
                ImportResult.Failed(ImportError.Storage())
            }
            activity.runOnUiThread { onImportResult(result) }
        }, "pet-import").start()
    }

    private fun onImportResult(result: ImportResult) {
        when (result) {
            is ImportResult.Done -> {
                prefs.packId = result.entry.id
                prefs.hasSeenWelcome = false
                reloadPets(result.entry.id)
                PetOverlayService.refresh(activity)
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
        post { smoothScrollTo(0, pickerCard.top) }
    }

    fun onNotificationPermissionResult() = Unit

    private object PetSizeHook {
        const val CUSTOM_MIN = 15f
        const val CUSTOM_MAX = 90f
    }
}
