package com.deepy.pet.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.deepy.pet.data.PetEntry
import com.deepy.pet.data.PetLibrary

/** 3-column pet grid with live previews, built-in packs, "不显示" and "导入". */
class PetPickerView(
    context: Context,
    private val palette: Palette,
    private val onSelect: (String) -> Unit,
    private val onImport: () -> Unit,
    private val onDelete: (PetEntry) -> Unit,
) : LinearLayout(context) {
    private var entries: List<PetEntry> = emptyList()
    private var selectedId: String = ""
    private var sizeKey: String = "medium"
    private val cellFrames = LinkedHashMap<String, Pair<FrameLayout, TextView>>()
    private val previews = LinkedHashMap<String, Pair<PetPreviewView, String>>()

    init {
        orientation = VERTICAL
    }

    fun setEntries(entries: List<PetEntry>, selectedId: String, sizeKey: String) {
        this.entries = entries
        this.selectedId = selectedId
        this.sizeKey = sizeKey
        removeAllViews()
        cellFrames.clear()
        previews.clear()
        val items = buildList<Item> {
            entries.forEach { add(Item.Pet(it)) }
            add(Item.NoPet)
            add(Item.Import)
        }
        val rows = (items.size + 2) / 3
        for (row in 0 until rows) {
            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = Ui.dp(context, 8f)
                }
            }
            for (col in 0 until 3) {
                val index = row * 3 + col
                if (index < items.size) {
                    rowView.addView(buildCell(items[index]))
                } else {
                    rowView.addView(View(context).apply {
                        layoutParams = LayoutParams(0, 1, 1f)
                    })
                }
            }
            addView(rowView)
        }
        paintSelection()
        previews.values.forEach { (view, id) -> view.setPet(id, sizeKey) }
    }

    fun setSelected(id: String) {
        selectedId = id
        paintSelection()
    }

    fun setSizeKey(key: String) {
        if (key == sizeKey) return
        sizeKey = key
        previews.values.forEach { (view, petId) -> view.setPet(petId, key) }
    }

    private sealed class Item {
        data class Pet(val entry: PetEntry) : Item()
        data object NoPet : Item()
        data object Import : Item()
    }

    private fun buildCell(item: Item): View {
        val cell = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(context, 4f)
                marginEnd = Ui.dp(context, 4f)
            }
        }
        val square = SquareFrame(context).apply {
            background = Ui.rounded(context, palette.card, 16f, palette.hairline, 1f)
            clipToOutline = true
        }
        val label = Ui.textView(context, "", 12.5f, palette.muted).apply {
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 6f)
            }
        }
        when (item) {
            is Item.Pet -> {
                val entry = item.entry
                val preview = PetPreviewView(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                }
                square.addView(preview)
                previews[entry.id] = preview to entry.id
                addPerch(square)
                label.text = entry.name
                cell.setOnClickListener { onSelect(entry.id) }
                if (!entry.builtin) {
                    cell.setOnLongClickListener {
                        onDelete(entry)
                        true
                    }
                }
                cellFrames[entry.id] = square to label
            }
            Item.NoPet -> {
                square.addView(Ui.textView(context, "不显示", 13f, palette.muted).apply {
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                })
                label.text = "不显示"
                cell.setOnClickListener { onSelect("none") }
                cellFrames["none"] = square to label
            }
            Item.Import -> {
                square.addView(Ui.textView(context, "+", 30f, palette.accent).apply {
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                })
                label.text = "导入"
                cell.setOnClickListener { onImport() }
                cellFrames["__import__"] = square to label
            }
        }
        cell.addView(square)
        cell.addView(label)
        return cell
    }

    private fun addPerch(square: FrameLayout) {
        square.addView(View(context).apply {
            background = Ui.rounded(context, palette.perch, 999f)
            layoutParams = FrameLayout.LayoutParams(Ui.dp(context, 36f), Ui.dp(context, 6f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = Ui.dp(context, 8f)
            }
        })
    }

    private fun paintSelection() {
        cellFrames.forEach { (id, pair) ->
            val (frame, label) = pair
            val on = id == selectedId
            frame.background = Ui.rounded(
                context, palette.card, 16f,
                if (on) palette.accent else palette.hairline,
                if (on) 2f else 1f,
            )
            label.setTextColor(if (on) palette.ink else palette.muted)
        }
    }

    private class SquareFrame(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val size = MeasureSpec.getSize(widthMeasureSpec)
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
            )
        }
    }
}

@Suppress("unused")
private fun unusedPickerLib() = PetLibrary
