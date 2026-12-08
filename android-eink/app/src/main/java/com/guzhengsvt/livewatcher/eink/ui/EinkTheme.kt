package com.guzhengsvt.livewatcher.eink.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.guzhengsvt.livewatcher.eink.R
import com.guzhengsvt.livewatcher.eink.core.Channel
import com.guzhengsvt.livewatcher.eink.core.Room
import com.guzhengsvt.livewatcher.eink.data.EinkImageLoader

internal data class EinkPalette(
    val isDark: Boolean,
    val canvas: Int,
    val surface: Int,
    val subtleFill: Int,
    val pressedFill: Int,
    val ink: Int,
    val secondaryInk: Int,
    val mutedInk: Int,
    val strongBorder: Int,
    val hairline: Int,
    val accentBg: Int,
    val accentFg: Int,
) {
    companion object {
        fun of(dark: Boolean): EinkPalette = if (dark) {
            EinkPalette(
                isDark = true,
                canvas = Color.BLACK,
                surface = Color.BLACK,
                subtleFill = 0xFF1A1A1A.toInt(),
                pressedFill = 0xFF333333.toInt(),
                ink = Color.WHITE,
                secondaryInk = 0xFFDDDDDD.toInt(),
                mutedInk = 0xFFAAAAAA.toInt(),
                strongBorder = Color.WHITE,
                hairline = 0xFF777777.toInt(),
                accentBg = Color.WHITE,
                accentFg = Color.BLACK,
            )
        } else {
            EinkPalette(
                isDark = false,
                canvas = Color.WHITE,
                surface = Color.WHITE,
                subtleFill = 0xFFF2F2F2.toInt(),
                pressedFill = 0xFFDCDCDC.toInt(),
                ink = Color.BLACK,
                secondaryInk = 0xFF2B2B2B.toInt(),
                mutedInk = 0xFF555555.toInt(),
                strongBorder = Color.BLACK,
                hairline = 0xFF888888.toInt(),
                accentBg = Color.BLACK,
                accentFg = Color.WHITE,
            )
        }
    }
}

internal class EinkStyle(
    val context: Context,
    val palette: EinkPalette,
    val fontScale: Float,
    val textOnly: Boolean,
) {
    fun dp(value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics,
        ).toInt().coerceAtLeast(if (value > 0f) 1 else 0)

    fun dp(value: Int): Int = dp(value.toFloat())

    fun sp(baseSp: Float): Float = (baseSp * fontScale).coerceIn(10f, 52f)

    fun boxDrawable(
        fillColor: Int = palette.surface,
        borderColor: Int = palette.strongBorder,
        borderDp: Float = 1f,
        cornerDp: Float = 4f,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fillColor)
        if (borderDp > 0f) setStroke(dp(borderDp), borderColor)
        if (cornerDp > 0f) cornerRadius = dp(cornerDp).toFloat()
    }

    fun pressableDrawable(
        normalFill: Int = palette.surface,
        pressedFill: Int = palette.pressedFill,
        borderColor: Int = palette.strongBorder,
        borderDp: Float = 1f,
        cornerDp: Float = 4f,
    ): StateListDrawable = StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            boxDrawable(pressedFill, borderColor, borderDp, cornerDp),
        )
        addState(
            intArrayOf(-android.R.attr.state_enabled),
            boxDrawable(palette.subtleFill, palette.hairline, borderDp, cornerDp),
        )
        addState(
            intArrayOf(),
            boxDrawable(normalFill, borderColor, borderDp, cornerDp),
        )
    }

    fun label(
        text: CharSequence,
        spSize: Float = 14f,
        bold: Boolean = false,
        color: Int = palette.ink,
        maxLines: Int = Int.MAX_VALUE,
        tnum: Boolean = false,
    ): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(spSize))
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        includeFontPadding = false
        if (maxLines != Int.MAX_VALUE) {
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
        }
        if (tnum) fontFeatureSettings = "tnum"
    }

    fun button(
        text: CharSequence,
        primary: Boolean = false,
        compact: Boolean = false,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(if (compact) 12.5f else 13.5f))
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        val padH = dp(if (compact) 10 else 14)
        val padV = dp(if (compact) 6 else 9)
        setPadding(padH, padV, padH, padV)
        minHeight = dp(if (compact) 32 else 40)
        isEnabled = enabled
        if (enabled) {
            setTextColor(if (primary) palette.accentFg else palette.ink)
            background = pressableDrawable(
                normalFill = if (primary) palette.accentBg else palette.surface,
                pressedFill = if (primary) palette.secondaryInk else palette.pressedFill,
                borderColor = palette.strongBorder,
                borderDp = if (primary) 1.5f else 1f,
                cornerDp = 4f,
            )
            setOnClickListener { onClick() }
        } else {
            setTextColor(palette.mutedInk)
            background = boxDrawable(palette.subtleFill, palette.hairline, 1f, 4f)
        }
    }

    fun badge(
        text: CharSequence,
        inverted: Boolean = true,
        compact: Boolean = true,
    ): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(if (compact) 10.5f else 11.5f))
        typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        fontFeatureSettings = "tnum"
        setTextColor(if (inverted) palette.accentFg else palette.ink)
        background = boxDrawable(
            fillColor = if (inverted) palette.accentBg else palette.subtleFill,
            borderColor = palette.strongBorder,
            borderDp = if (inverted) 0f else 1f,
            cornerDp = 3f,
        )
        val ph = dp(if (compact) 5 else 7)
        val pv = dp(if (compact) 2 else 3)
        setPadding(ph, pv, ph, pv)
    }

    fun divider(thicknessDp: Float = 1f, color: Int = palette.hairline): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(thicknessDp),
        )
        setBackgroundColor(color)
    }

    fun vDivider(thicknessDp: Float = 1f, color: Int = palette.strongBorder): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            dp(thicknessDp),
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        setBackgroundColor(color)
    }

    fun card(paddingDp: Int = 12, borderDp: Float = 1.25f): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = boxDrawable(
            fillColor = palette.surface,
            borderColor = palette.strongBorder,
            borderDp = borderDp,
            cornerDp = 5f,
        )
        val p = dp(paddingDp)
        setPadding(p, p, p, p)
    }

    fun scrollView(): ScrollView = ScrollView(context).apply {
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = true
        scrollBarFadeDuration = 0
        isFillViewport = true
    }

    fun segmentedControl(
        tabs: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = boxDrawable(palette.surface, palette.strongBorder, 1.25f, 4f)
        val pad = dp(2)
        setPadding(pad, pad, pad, pad)
        tabs.forEachIndexed { idx, title ->
            val selected = idx == selectedIndex
            val item = TextView(context).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f))
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (selected) palette.accentFg else palette.ink)
                background = if (selected) {
                    boxDrawable(palette.accentBg, palette.strongBorder, 0f, 3f)
                } else {
                    pressableDrawable(palette.surface, palette.pressedFill, Color.TRANSPARENT, 0f, 3f)
                }
                val pv = dp(7)
                val ph = dp(6)
                setPadding(ph, pv, ph, pv)
                setOnClickListener { if (!selected) onSelect(idx) }
            }
            addView(
                item,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
        }
    }

    fun switchWidget(
        checked: Boolean,
        enabled: Boolean = true,
        onToggle: (Boolean) -> Unit,
    ): Switch = Switch(context).apply {
        isChecked = checked
        isEnabled = enabled
        showText = false
        thumbTintList = ColorStateList.valueOf(palette.ink)
        trackTintList = ColorStateList.valueOf(if (checked) palette.mutedInk else palette.hairline)
        setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
    }

    fun ovalDrawable(
        fillColor: Int = palette.surface,
        borderColor: Int = palette.strongBorder,
        borderDp: Float = 1f,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fillColor)
        if (borderDp > 0f) setStroke(dp(borderDp), borderColor)
    }

    fun avatarView(room: Room, sizeDp: Int, liveBorder: Boolean = false): FrameLayout {
        val innerPx = dp(sizeDp)
        val circle = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(innerPx, innerPx)
            background = ovalDrawable(
                fillColor = palette.subtleFill,
                borderColor = Color.TRANSPARENT,
                borderDp = 0f,
            )
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }
        val initial = label(
            text = room.displayName.take(1),
            spSize = (sizeDp * 0.42f).coerceIn(11f, 28f),
            bold = true,
            color = palette.ink,
        ).apply {
            gravity = Gravity.CENTER
        }
        circle.addView(
            initial,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        if (!textOnly && !room.face.isNullOrBlank()) {
            val iv = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = View.GONE
            }
            circle.addView(
                iv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            val req = maxOf(64, innerPx)
            EinkImageLoader.load(
                context = context,
                imageView = iv,
                rawUrl = room.face,
                maxWidth = req,
                maxHeight = req,
                textOnly = false,
                cacheOnDisk = true,
            ) { ok ->
                iv.visibility = if (ok) View.VISIBLE else View.GONE
            }
        }
        val innerRim = View(context).apply {
            background = ovalDrawable(Color.TRANSPARENT, palette.hairline, 0.75f)
        }
        circle.addView(
            innerRim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        if (!liveBorder) {
            return circle
        }
        val ringGapDp = (sizeDp * 0.045f).coerceAtLeast(2.5f)
        val ringStrokeDp = (sizeDp * 0.03f).coerceAtLeast(1.75f)
        val totalPadPx = dp(ringGapDp + ringStrokeDp)
        val totalSizePx = innerPx + totalPadPx * 2
        return FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(totalSizePx, totalSizePx)
            background = ovalDrawable(palette.canvas, palette.strongBorder, ringStrokeDp)
            setPadding(totalPadPx, totalPadPx, totalPadPx, totalPadPx)
            addView(
                circle,
                FrameLayout.LayoutParams(innerPx, innerPx, Gravity.CENTER),
            )
        }
    }

    fun overlayPill(
        text: CharSequence,
        iconRes: Int? = null,
        compact: Boolean = false,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val fill = 0xE6000000.toInt()
        val rim = if (palette.isDark) 0x80FFFFFF.toInt() else Color.TRANSPARENT
        background = boxDrawable(fill, rim, if (palette.isDark) 0.75f else 0f, 999f)
        val ph = dp(if (compact) 6 else 8)
        val pv = dp(if (compact) 2 else 3)
        setPadding(ph, pv, ph, pv)
        if (iconRes != null) {
            val iconSize = dp(if (compact) 11 else 12)
            val iv = ImageView(context).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }
            addView(
                iv,
                LinearLayout.LayoutParams(iconSize, iconSize).apply {
                    marginEnd = dp(3)
                },
            )
        }
        addView(
            label(
                text = text,
                spSize = if (compact) 10f else 11f,
                bold = true,
                color = Color.WHITE,
                maxLines = 1,
                tnum = true,
            ),
        )
    }

    fun livePreview(
        room: Room,
        cornerDp: Float = 10f,
        compact: Boolean = false,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null,
    ): FrameLayout {
        val box = AspectRatioFrameLayout(context, 16f / 9f).apply {
            background = boxDrawable(palette.subtleFill, Color.TRANSPARENT, 0f, cornerDp)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(cornerDp).toFloat())
                }
            }
            clipToOutline = true
            setOnClickListener { onClick() }
            if (onLongClick != null) {
                setOnLongClickListener {
                    onLongClick()
                    true
                }
            }
        }

        val placeholder = ImageView(context).apply {
            setImageResource(R.drawable.ic_tv_placeholder)
            imageTintList = ColorStateList.valueOf(palette.mutedInk)
            scaleType = ImageView.ScaleType.CENTER
        }
        box.addView(
            placeholder,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val iv = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        box.addView(
            iv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val marginPx = dp(if (compact) 6 else 9)
        val liveBadge = label("直播", spSize = if (compact) 10f else 11f, bold = true, color = Color.WHITE).apply {
            background = boxDrawable(
                fillColor = Color.BLACK,
                borderColor = if (palette.isDark) 0x80FFFFFF.toInt() else Color.TRANSPARENT,
                borderDp = if (palette.isDark) 0.75f else 0f,
                cornerDp = 4f,
            )
            setPadding(dp(if (compact) 5 else 6), dp(2), dp(if (compact) 5 else 6), dp(2))
        }
        box.addView(
            liveBadge,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            ).apply { setMargins(marginPx, marginPx, marginPx, marginPx) },
        )

        val coverChip = overlayPill("封面 · 非实时", iconRes = null, compact = compact).apply {
            visibility = View.GONE
        }
        box.addView(
            coverChip,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START,
            ).apply { setMargins(marginPx, marginPx, marginPx, marginPx) },
        )

        val audienceChip = overlayPill(room.audience, iconRes = R.drawable.ic_person_small, compact = compact)
        box.addView(
            audienceChip,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END,
            ).apply { setMargins(marginPx, marginPx, marginPx, marginPx) },
        )

        EinkImageLoader.loadWithFallback(
            context = context,
            imageView = iv,
            primaryUrl = room.keyframe,
            fallbackUrl = room.cover,
            maxWidth = 360,
            maxHeight = 202,
            textOnly = textOnly,
            cacheOnDisk = false,
        ) { ok, usedFallback ->
            iv.visibility = if (ok) View.VISIBLE else View.GONE
            placeholder.visibility = if (ok) View.GONE else View.VISIBLE
            coverChip.visibility = if (ok && usedFallback) View.VISIBLE else View.GONE
        }

        val rim = View(context).apply {
            background = boxDrawable(Color.TRANSPARENT, palette.strongBorder, 1f, cornerDp)
        }
        box.addView(
            rim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        return box
    }

    fun liveCard(
        channel: Channel,
        compact: Boolean,
        host: EinkHost,
    ): LinearLayout {
        val room = channel.room
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                livePreview(
                    room = room,
                    cornerDp = if (compact) 8f else 10f,
                    compact = compact,
                    onClick = { host.openRoomDirect(room.id) },
                    onLongClick = { host.openRoomAction(room) },
                ),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )

            val infoRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP

                val avatarSize = if (compact) 26 else 34
                val avatar = avatarView(room, avatarSize).apply {
                    setOnClickListener { host.openDetail(room.uid) }
                }
                addView(
                    avatar,
                    LinearLayout.LayoutParams(dp(avatarSize), dp(avatarSize)).apply {
                        marginEnd = dp(if (compact) 6 else 8)
                    },
                )

                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(
                        label(
                            text = room.displayTitle,
                            spSize = if (compact) 12.5f else 14f,
                            bold = true,
                            color = palette.ink,
                            maxLines = 2,
                        ),
                    )
                    addView(
                        label(
                            text = room.displayName,
                            spSize = if (compact) 11f else 12.5f,
                            color = palette.secondaryInk,
                            maxLines = 1,
                        ),
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = dp(2) },
                    )
                    room.liveMeta(includingViewers = false)?.let { meta ->
                        addView(
                            label(
                                text = meta,
                                spSize = if (compact) 10f else 11.5f,
                                color = palette.mutedInk,
                                maxLines = 1,
                                tnum = true,
                            ),
                            LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            ).apply { topMargin = dp(1) },
                        )
                    }
                    setOnClickListener { host.openRoomDirect(room.id) }
                    setOnLongClickListener {
                        host.openRoomAction(room)
                        true
                    }
                }
                addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                val moreSize = dp(if (compact) 20 else 24)
                val moreIconSize = dp(if (compact) 12 else 14)
                val moreBtn = FrameLayout(context).apply {
                    background = pressableDrawable(
                        normalFill = palette.subtleFill,
                        pressedFill = palette.pressedFill,
                        borderColor = palette.hairline,
                        borderDp = 0.75f,
                        cornerDp = 999f,
                    )
                    val icon = ImageView(context).apply {
                        setImageResource(R.drawable.ic_more_horiz)
                        imageTintList = ColorStateList.valueOf(palette.secondaryInk)
                        scaleType = ImageView.ScaleType.CENTER
                    }
                    addView(
                        icon,
                        FrameLayout.LayoutParams(moreIconSize, moreIconSize, Gravity.CENTER),
                    )
                    contentDescription = "更多操作"
                    setOnClickListener { host.openRoomAction(room) }
                }
                addView(
                    moreBtn,
                    LinearLayout.LayoutParams(moreSize, moreSize).apply {
                        marginStart = dp(if (compact) 3 else 4)
                    },
                )
            }
            addView(
                infoRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(7) },
            )
        }
    }

    fun followingTile(
        channel: Channel,
        avatarSizeDp: Int,
        host: EinkHost,
    ): LinearLayout {
        val room = channel.room
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = pressableDrawable(
                normalFill = Color.TRANSPARENT,
                pressedFill = palette.pressedFill,
                borderColor = Color.TRANSPARENT,
                borderDp = 0f,
                cornerDp = 8f,
            )
            val p = dp(3)
            setPadding(p, dp(2), p, dp(2))

            addView(avatarView(room, avatarSizeDp))

            val nameView = label(
                text = room.displayName,
                spSize = 12.5f,
                bold = true,
                color = palette.ink,
                maxLines = 1,
            ).apply {
                gravity = Gravity.CENTER
                if (!channel.alerts) {
                    val bell = ContextCompat.getDrawable(context, R.drawable.ic_bell_slash)?.mutate()
                    if (bell != null) {
                        val iconSz = dp(11)
                        bell.setTint(palette.mutedInk)
                        bell.setBounds(0, 0, iconSz, iconSz)
                        setCompoundDrawablesRelative(null, null, bell, null)
                        compoundDrawablePadding = dp(3)
                    }
                }
            }
            addView(
                nameView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(4) },
            )

            val caption = label(
                text = channel.tileCaption,
                spSize = 11f,
                color = palette.secondaryInk,
                maxLines = 2,
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            addView(
                caption,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2) },
            )

            setOnClickListener { host.openDetail(room.uid) }
            setOnLongClickListener {
                host.openRoomAction(room)
                true
            }
        }
    }

    fun issueBanner(text: String, onDismiss: () -> Unit): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = boxDrawable(palette.subtleFill, palette.strongBorder, 1.25f, 4f)
            val p = dp(10)
            setPadding(p, p, p, p)
            addView(
                badge("提示", inverted = true, compact = true),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(8) },
            )
            addView(
                label(text, 13f, color = palette.ink).apply {
                    setTextIsSelectable(true)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(
                button("关闭", compact = true, onClick = onDismiss),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(8) },
            )
        }

    fun emptyBox(
        title: String,
        description: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ): LinearLayout = card(paddingDp = 20, borderDp = 1f).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(label(title, 16f, bold = true, color = palette.ink).apply {
            gravity = Gravity.CENTER
        })
        addView(
            label(description, 13f, color = palette.secondaryInk).apply {
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6) },
        )
        if (actionLabel != null && onAction != null) {
            addView(
                button(actionLabel, primary = true, onClick = onAction),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(12) },
            )
        }
    }

    fun paginationBar(
        pageIndex: Int,
        pageCount: Int,
        extraStatus: String?,
        onPrev: () -> Unit,
        onNext: () -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pv = dp(6)
        setPadding(0, pv, 0, pv)
        val hasPrev = pageIndex > 0
        val hasNext = pageIndex + 1 < pageCount
        addView(button("◀ 上一页", compact = true, enabled = hasPrev, onClick = onPrev))
        val infoText = buildString {
            if (pageCount > 0) append("第 ${pageIndex + 1} / $pageCount 页")
            else append("第 1 / 1 页")
            if (!extraStatus.isNullOrBlank()) append(" · $extraStatus")
        }
        addView(
            label(infoText, 12.5f, color = palette.secondaryInk, tnum = true).apply {
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            },
        )
        addView(button("下一页 ▶", compact = true, enabled = hasNext, onClick = onNext))
    }
}

internal class AspectRatioFrameLayout(
    context: Context,
    private val ratio: Float = 16f / 9f,
) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        if (widthMode != MeasureSpec.UNSPECIFIED && widthSize > 0) {
            val targetHeight = (widthSize / ratio).toInt().coerceAtLeast(1)
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(widthSize, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(targetHeight, MeasureSpec.EXACTLY),
            )
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}

internal interface EinkHost {
    fun openRoomAction(room: Room)
    fun openRoomDirect(roomId: Long)
    fun openProfile(uid: Long)
    fun showQrCode(title: String, url: String)
    fun copyUrl(label: String, url: String)
    fun openDetail(uid: Long)
    fun closeDetail()
    fun openFollowDialog()
    fun openFeedDialog(feedId: String?, defaultUid: Long?)
    fun openTimelineSourcesDialog()
    fun openManageFeedsDialog()
    fun openChannelScheduleDialog(uid: Long)
    fun openRulesDialog(uid: Long?)
    fun refreshNow()
    fun refreshFeedsNow()
    fun triggerFullRefresh()
    fun recordPageTurn()
    fun toggleFullscreen()
}

internal class EinkRefreshHelper(private val overlay: View) {
    private val handler = Handler(Looper.getMainLooper())
    private var running = false

    fun purgeGhosting() {
        if (running) return
        running = true
        overlay.setBackgroundColor(Color.BLACK)
        overlay.visibility = View.VISIBLE
        overlay.bringToFront()
        handler.postDelayed({
            overlay.setBackgroundColor(Color.WHITE)
            handler.postDelayed({
                overlay.visibility = View.GONE
                running = false
            }, 65L)
        }, 65L)
    }
}
