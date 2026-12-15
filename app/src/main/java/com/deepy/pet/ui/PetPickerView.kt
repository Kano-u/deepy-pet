package com.deepy.pet.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.deepy.pet.R
import com.deepy.pet.data.PetEntry

/**
 * 3-column pet grid with live fixed-size previews. Selection uses a 2dp accent border, soft
 * selected background, bold accent label and a check mark; imported pets can be long-pressed to
 * delete. Uses a RecyclerView so off-screen previews release their decoded sheets.
 */
class PetPickerView(
    context: Context,
    private val palette: Palette,
    private val onSelect: (String) -> Unit,
    private val onDelete: (PetEntry) -> Unit,
) : LinearLayout(context) {
    private val recycler = RecyclerView(context)
    private val hint: TextView
    private val adapter = Adapter()
    private var entries: List<PetEntry> = emptyList()
    private var selectedId: String = ""

    init {
        orientation = VERTICAL
        val gap = Ui.dp(context, 12f)
        recycler.layoutManager = GridLayoutManager(context, 3)
        recycler.adapter = adapter
        recycler.isNestedScrollingEnabled = false
        recycler.overScrollMode = View.OVER_SCROLL_NEVER
        recycler.setHasFixedSize(false)
        recycler.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(outRect: android.graphics.Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
                val pos = parent.getChildAdapterPosition(view)
                if (pos == RecyclerView.NO_POSITION) return
                val col = pos % 3
                outRect.left = gap * col / 3
                outRect.right = gap * (2 - col) / 3
                outRect.top = if (pos >= 3) gap else 0
            }
        })
        recycler.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        addView(recycler)

        hint = Ui.textView(context, context.getString(R.string.pet_import_hint), 13f, palette.faint).apply {
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 10f)
            }
        }
        addView(hint)
    }

    fun setEntries(entries: List<PetEntry>, selectedId: String, forceIds: Set<String> = emptySet()) {
        this.entries = entries
        this.selectedId = selectedId
        adapter.reloadIds.clear()
        adapter.reloadIds.addAll(forceIds)
        adapter.notifyDataSetChanged()
        hint.visibility = if (entries.any { !it.builtin }) View.VISIBLE else View.GONE
    }

    fun setSelected(id: String) {
        if (id == selectedId) return
        selectedId = id
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    /** Reloads the preview for [id] (same-id replacement) on the next bind of that cell. */
    fun forceReload(id: String) {
        adapter.reloadIds += id
        val index = entries.indexOfFirst { it.id == id }
        if (index >= 0) adapter.notifyItemChanged(index)
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.VH>() {
        val reloadIds = HashSet<String>()

        inner class VH(val root: LinearLayout) : RecyclerView.ViewHolder(root) {
            val square: SquareFrame = root.getChildAt(0) as SquareFrame
            val preview: PetPreviewView = square.getChildAt(0) as PetPreviewView
            val check: ImageView = square.getChildAt(1) as ImageView
            val label: TextView = root.getChildAt(1) as TextView
        }

        override fun getItemCount(): Int = entries.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val density = parent.resources.displayMetrics.density
            val root = LinearLayout(parent.context).apply {
                orientation = VERTICAL
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT,
                )
                isClickable = true
                isFocusable = true
                clipChildren = false
                clipToPadding = false
            }
            val square = SquareFrame(parent.context)
            val preview = PetPreviewView(parent.context, pickerMode = true).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            }
            square.addView(preview)
            val check = ImageView(parent.context).apply {
                setImageResource(R.drawable.ic_check)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(
                    Ui.dp(parent.context, 18f),
                    Ui.dp(parent.context, 18f),
                    Gravity.TOP or Gravity.END,
                ).apply {
                    topMargin = Ui.dp(parent.context, 8f)
                    marginEnd = Ui.dp(parent.context, 8f)
                }
            }
            square.addView(check)
            val label = Ui.textView(parent.context, "", 13f, palette.muted).apply {
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(parent.context, 6f)
                }
            }
            root.addView(square, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                // Keep square via SquareFrame width match + custom measure.
            })
            root.addView(label)
            // Press feedback: 0.97 while down, restored on up/cancel/recycle.
            root.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> animateScale(v, 0.97f)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animateScale(v, 1f)
                    MotionEvent.ACTION_OUTSIDE -> animateScale(v, 1f)
                }
                false
            }
            return VH(root).also {
                // Square sizing needs the actual measured width; SquareFrame handles its own height.
                it.preview.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            }
        }

        private fun animateScale(view: View, scale: Float) {
            view.animate().cancel()
            if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
                view.scaleX = scale
                view.scaleY = scale
                return
            }
            view.animate().scaleX(scale).scaleY(scale).setDuration(com.deepy.pet.Motion.PRESS_MS).start()
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val entry = entries.getOrNull(position) ?: return
            val on = entry.id == selectedId
            animateScale(holder.root, 1f)
            holder.square.background = Ui.rounded(
                holder.square.context,
                if (on) palette.accentSoft else Color.TRANSPARENT,
                16f,
                if (on) palette.accent else palette.hairline,
                if (on) 2f else 1f,
            )
            holder.check.visibility = if (on) View.VISIBLE else View.GONE
            holder.check.setColorFilter(palette.accent, PorterDuff.Mode.SRC_IN)
            holder.label.text = entry.name
            holder.label.setTextColor(if (on) palette.accent else palette.muted)
            holder.label.setTypeface(Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL))
            holder.root.isSelected = on
            holder.root.contentDescription = holder.root.context.getString(R.string.a11y_select_pet, entry.name)
            val force = reloadIds.remove(entry.id)
            holder.preview.setPet(entry.id, "medium", forceReload = force)
            holder.root.setOnClickListener { onSelect(entry.id) }
            if (!entry.builtin) {
                holder.root.setOnLongClickListener {
                    onDelete(entry)
                    true
                }
            } else {
                holder.root.setOnLongClickListener(null)
                holder.root.isLongClickable = false
            }
        }

        override fun onViewRecycled(holder: VH) {
            animateScale(holder.root, 1f)
            super.onViewRecycled(holder)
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

    @Suppress("unused")
    private fun unusedDrawable(d: GradientDrawable?) = Unit

    @Suppress("unused")
    private fun unusedInflater(i: LayoutInflater?) = Unit
}
