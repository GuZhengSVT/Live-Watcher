package com.guzhengsvt.livewatcher.eink.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.guzhengsvt.livewatcher.eink.core.CategoryRules
import com.guzhengsvt.livewatcher.eink.core.Channel
import com.guzhengsvt.livewatcher.eink.core.FeedMeta
import com.guzhengsvt.livewatcher.eink.core.LiveArea
import com.guzhengsvt.livewatcher.eink.core.QrCodeEncoder
import com.guzhengsvt.livewatcher.eink.core.Room
import com.guzhengsvt.livewatcher.eink.core.Station
import com.guzhengsvt.livewatcher.eink.core.TimelineViewData
import com.guzhengsvt.livewatcher.eink.core.availableAreas
import com.guzhengsvt.livewatcher.eink.data.LinkOpener
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object EinkDialogs {
    private fun createFrameDialog(
        context: Context,
        style: EinkStyle,
        title: String,
        maxWidthDp: Int = 520,
        bodyContent: (Dialog, LinearLayout, () -> Unit) -> View?,
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dm = context.resources.displayMetrics
        val dialogWidth = minOf(dm.widthPixels - style.dp(24), style.dp(maxWidthDp))
        val maxScrollHeight = (dm.heightPixels * 0.62f).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = style.boxDrawable(
                fillColor = style.palette.surface,
                borderColor = style.palette.strongBorder,
                borderDp = 2f,
                cornerDp = 6f,
            )
            val p = style.dp(14)
            setPadding(p, p, p, p)
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                style.label(title, 16.5f, bold = true, maxLines = 2),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(
                style.button("关闭", compact = true) { dialog.dismiss() },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = style.dp(8) },
            )
        }
        root.addView(header)
        root.addView(
            style.divider(1f, style.palette.strongBorder),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(1)).apply {
                topMargin = style.dp(10)
                bottomMargin = style.dp(10)
            },
        )

        val bodyColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = MeasureSpec.makeMeasureSpec(maxScrollHeight, MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            scrollBarFadeDuration = 0
            addView(
                bodyColumn,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val footer = bodyContent(dialog, bodyColumn) { dialog.dismiss() }
        if (footer != null) {
            root.addView(
                style.divider(1f, style.palette.hairline),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(1)).apply {
                    topMargin = style.dp(10)
                    bottomMargin = style.dp(10)
                },
            )
            root.addView(footer)
        }

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.18f)
            setWindowAnimations(0)
            setLayout(dialogWidth, WindowManager.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        return dialog
    }

    private fun styledInput(
        context: Context,
        style: EinkStyle,
        hint: String,
        initial: String = "",
        inputType: Int = InputType.TYPE_CLASS_TEXT,
    ): EditText = EditText(context).apply {
        setText(initial)
        if (initial.isNotEmpty()) setSelection(initial.length)
        this.hint = hint
        this.inputType = inputType
        isSingleLine = true
        setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sp(14f))
        setTextColor(style.palette.ink)
        setHintTextColor(style.palette.mutedInk)
        background = style.boxDrawable(
            fillColor = style.palette.surface,
            borderColor = style.palette.strongBorder,
            borderDp = 1.25f,
            cornerDp = 4f,
        )
        val ph = style.dp(10)
        val pv = style.dp(9)
        setPadding(ph, pv, ph, pv)
    }

    fun showConfirmDialog(
        context: Context,
        style: EinkStyle,
        title: String,
        message: String,
        confirmLabel: String,
        onConfirm: () -> Unit,
    ) {
        createFrameDialog(context, style, title, maxWidthDp = 420) { dialog, body, _ ->
            body.addView(style.label(message, 14f, color = style.palette.secondaryInk))
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(
                    style.button("取消") { dialog.dismiss() },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = style.dp(8)
                    },
                )
                addView(
                    style.button(confirmLabel, primary = true) {
                        dialog.dismiss()
                        onConfirm()
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
        }
    }

    fun showFollowDialog(
        context: Context,
        style: EinkStyle,
        onSubmit: (String, onDone: (String?) -> Unit) -> Unit,
    ) {
        createFrameDialog(context, style, "添加 UP 主", maxWidthDp = 460) { dialog, body, _ ->
            body.addView(
                style.label(
                    "输入 UID，或粘贴 B 站个人空间、直播间链接。",
                    13f,
                    color = style.palette.secondaryInk,
                ),
            )
            val input = styledInput(
                context,
                style,
                hint = "UID、space.bilibili.com/... 或 live.bilibili.com/...",
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            )
            body.addView(
                input,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = style.dp(10) },
            )
            val statusLabel = style.label("", 12.5f, color = style.palette.ink).apply {
                visibility = View.GONE
            }
            body.addView(
                statusLabel,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = style.dp(8) },
            )

            var submitting = false
            lateinit var submitBtn: TextView
            lateinit var cancelBtn: TextView

            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                cancelBtn = style.button("取消") {
                    if (!submitting) dialog.dismiss()
                }
                submitBtn = style.button("添加关注", primary = true) {
                    if (submitting) return@button
                    val text = input.text.toString().trim()
                    if (text.isEmpty()) {
                        statusLabel.text = "请输入 UID 或链接。"
                        statusLabel.visibility = View.VISIBLE
                        return@button
                    }
                    submitting = true
                    submitBtn.text = "查找中…"
                    submitBtn.isEnabled = false
                    cancelBtn.isEnabled = false
                    statusLabel.text = "正在查找直播间…"
                    statusLabel.visibility = View.VISIBLE
                    onSubmit(text) { err ->
                        submitting = false
                        if (err == null) {
                            dialog.dismiss()
                        } else {
                            submitBtn.text = "添加关注"
                            submitBtn.isEnabled = true
                            cancelBtn.isEnabled = true
                            statusLabel.text = err
                            statusLabel.visibility = View.VISIBLE
                        }
                    }
                }
                addView(
                    cancelBtn,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = style.dp(8)
                    },
                )
                addView(
                    submitBtn,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
        }
    }

    fun showRoomActionDialog(
        context: Context,
        style: EinkStyle,
        room: Room,
        host: EinkHost,
    ) {
        createFrameDialog(context, style, room.displayName, maxWidthDp = 440) { dialog, body, _ ->
            body.addView(style.label(room.displayTitle, 14.5f, bold = true))
            val meta = room.liveMeta(includingViewers = true) ?: room.statusLabel
            body.addView(
                style.label(meta, 12.5f, color = style.palette.secondaryInk, tnum = true),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = style.dp(4); bottomMargin = style.dp(10) },
            )
            body.addView(
                style.label(room.webUrl, 12f, color = style.palette.mutedInk, maxLines = 1).apply {
                    setTextIsSelectable(true)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = style.dp(10) },
            )

            fun addAction(text: String, primary: Boolean = false, action: () -> Unit) {
                body.addView(
                    style.button(text, primary = primary) {
                        dialog.dismiss()
                        action()
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = style.dp(6) },
                )
            }

            addAction(if (room.isLive) "打开直播间（客户端 / 浏览器）" else "打开直播间页面", primary = true) {
                host.openRoomDirect(room.id)
            }
            addAction("扫码观看（手机扫码）") {
                host.showQrCode("${room.displayName} · 直播间 ${room.id}", room.webUrl)
            }
            addAction("复制直播间链接") {
                host.copyUrl("直播间链接", room.webUrl)
            }
            addAction("打开 B 站空间 / 动态") {
                host.openProfile(room.uid)
            }
            addAction("查看主播详情与设置") {
                host.openDetail(room.uid)
            }
            null
        }
    }

    fun showQrCodeDialog(
        context: Context,
        style: EinkStyle,
        title: String,
        url: String,
    ) {
        createFrameDialog(context, style, "扫码打开", maxWidthDp = 420) { dialog, body, _ ->
            body.gravity = Gravity.CENTER_HORIZONTAL
            body.addView(
                style.label(title, 14f, bold = true).apply { gravity = Gravity.CENTER },
            )
            val dm = context.resources.displayMetrics
            val qrPx = minOf(dm.widthPixels, dm.heightPixels, style.dp(240)) - style.dp(24)
            val bitmap = QrCodeEncoder.toBitmap(url, qrPx.coerceAtLeast(160))
            if (bitmap != null) {
                val frame = FrameLayout(context).apply {
                    background = style.boxDrawable(Color.WHITE, style.palette.strongBorder, 1.5f, 4f)
                    val p = style.dp(6)
                    setPadding(p, p, p, p)
                    addView(
                        ImageView(context).apply {
                            setImageBitmap(bitmap)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                        },
                        FrameLayout.LayoutParams(qrPx, qrPx),
                    )
                }
                body.addView(
                    frame,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = style.dp(10) },
                )
            } else {
                body.addView(
                    style.label("链接过长，无法生成二维码，请直接复制或浏览器打开。", 13f),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = style.dp(10) },
                )
            }
            body.addView(
                style.label(url, 12f, color = style.palette.secondaryInk).apply {
                    gravity = Gravity.CENTER
                    setTextIsSelectable(true)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = style.dp(8) },
            )

            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(
                    style.button("复制链接") {
                        LinkOpener.copyUrl(context, "链接", url)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = style.dp(8)
                    },
                )
                addView(
                    style.button("浏览器打开", primary = true) {
                        dialog.dismiss()
                        LinkOpener.openWeb(context, url)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
        }
    }

    fun showFeedDialog(
        context: Context,
        style: EinkStyle,
        feed: FeedMeta?,
        defaultUid: Long?,
        channels: List<Channel>,
        onSave: (url: String, uid: Long?, done: (String?) -> Unit) -> Unit,
        onToggleVisible: (FeedMeta, Boolean, done: (String?) -> Unit) -> Unit,
        onRemove: (FeedMeta, done: (String?) -> Unit) -> Unit,
    ) {
        val title = if (feed == null) "导入 ICS 订阅" else "编辑订阅"
        createFrameDialog(context, style, title, maxWidthDp = 500) { dialog, body, _ ->
            var selectedUid: Long? = if (feed == null) defaultUid else feed.uid
            var chooseChannel = false
            var showWarnings = false

            body.addView(
                style.label(
                    "支持 https:// 与 webcal:// 开头的日历链接，日程按本机时区显示。",
                    13f,
                    color = style.palette.secondaryInk,
                ),
            )
            val input = styledInput(
                context,
                style,
                hint = "https://…/schedule.ics",
                initial = feed?.url.orEmpty(),
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            )
            body.addView(
                input,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = style.dp(8) },
            )

            val showSample = feed == null &&
                (defaultUid == null || channels.any { it.id == defaultUid && it.room.id == 25034104L })
            if (showSample) {
                val sampleBtn = style.button("填入明前奶绿的示例周表", compact = true) {
                    input.setText("https://laplace.live/schedule.ics")
                    input.setSelection(input.text.length)
                    if (selectedUid == null) {
                        selectedUid = channels.firstOrNull { it.room.id == 25034104L }?.id
                    }
                }
                body.addView(
                    sampleBtn,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = style.dp(6) },
                )
            }

            // Channel association picker
            val pickerCard = style.card(paddingDp = 10, borderDp = 1f)
            val selectedLabel = style.label("", 13.5f, color = style.palette.secondaryInk, maxLines = 1)
            val optionsContainer = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }

            fun refreshChannelSelection() {
                val name = selectedUid?.let { uid ->
                    channels.firstOrNull { it.id == uid }?.room?.displayName ?: "UID $uid"
                } ?: "独立订阅"
                selectedLabel.text = "$name  ${if (chooseChannel) "▲" else "▼"}"
                optionsContainer.visibility = if (chooseChannel) View.VISIBLE else View.GONE
                optionsContainer.removeAllViews()
                if (chooseChannel) {
                    fun addOpt(label: String, uid: Long?) {
                        optionsContainer.addView(style.divider(1f, style.palette.hairline))
                        val isCur = selectedUid == uid
                        val row = style.label(
                            if (isCur) "● $label" else "○ $label",
                            13.5f,
                            bold = isCur,
                            color = style.palette.ink,
                        ).apply {
                            val pv = style.dp(8)
                            setPadding(style.dp(4), pv, style.dp(4), pv)
                            setOnClickListener {
                                selectedUid = uid
                                chooseChannel = false
                                refreshChannelSelection()
                            }
                        }
                        optionsContainer.addView(row)
                    }
                    addOpt("独立订阅", null)
                    channels.forEach { ch -> addOpt(ch.room.displayName, ch.id) }
                }
            }

            val pickerHeader = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val pv = style.dp(4)
                setPadding(0, pv, 0, pv)
                addView(
                    style.label("关联 UP 主", 14.5f, bold = true),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(selectedLabel)
                setOnClickListener {
                    chooseChannel = !chooseChannel
                    refreshChannelSelection()
                }
            }
            pickerCard.addView(pickerHeader)
            pickerCard.addView(optionsContainer)

            val statusLabel = style.label("", 12.5f, color = style.palette.ink).apply {
                visibility = View.GONE
            }

            if (feed != null) {
                pickerCard.addView(
                    style.divider(1f, style.palette.hairline),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(1)).apply {
                        topMargin = style.dp(6)
                        bottomMargin = style.dp(6)
                    },
                )
                val visibleRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(
                        style.label("在时间线显示", 14.5f),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    addView(
                        style.switchWidget(feed.visible) { visible ->
                            onToggleVisible(feed, visible) { err ->
                                if (err != null) {
                                    statusLabel.text = err
                                    statusLabel.visibility = View.VISIBLE
                                }
                            }
                        },
                    )
                }
                pickerCard.addView(visibleRow)
            }

            body.addView(
                pickerCard,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = style.dp(10) },
            )
            refreshChannelSelection()

            if (feed != null) {
                feed.updatedAt?.let { instant ->
                    val formatted = DateTimeFormatter.ofPattern("M月d日 HH:mm")
                        .withZone(ZoneId.systemDefault())
                        .format(instant)
                    body.addView(
                        style.label("最近同步 · $formatted", 12f, color = style.palette.mutedInk, tnum = true),
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = style.dp(8) },
                    )
                }

                if (feed.warnings.isNotEmpty()) {
                    val warnCard = style.card(paddingDp = 10, borderDp = 1f)
                    val warnText = style.label(
                        feed.warnings.joinToString("\n"),
                        12f,
                        color = style.palette.secondaryInk,
                    ).apply {
                        setTextIsSelectable(true)
                        visibility = View.GONE
                    }
                    val warnHeader = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        val hdr = style.label("日历解析提示（${feed.warnings.size}）", 13f, bold = true)
                        val arrow = style.label("▼", 12f)
                        addView(hdr, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(arrow)
                        setOnClickListener {
                            showWarnings = !showWarnings
                            warnText.visibility = if (showWarnings) View.VISIBLE else View.GONE
                            arrow.text = if (showWarnings) "▲" else "▼"
                        }
                    }
                    warnCard.addView(warnHeader)
                    warnCard.addView(
                        warnText,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = style.dp(6) },
                    )
                    body.addView(
                        warnCard,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = style.dp(8) },
                    )
                }

                body.addView(
                    style.button("取消订阅…") {
                        showConfirmDialog(
                            context,
                            style,
                            title = "取消这份日程订阅？",
                            message = "已同步的日程会一并移除。",
                            confirmLabel = "取消订阅",
                        ) {
                            onRemove(feed) { err ->
                                if (err == null) {
                                    dialog.dismiss()
                                } else {
                                    statusLabel.text = err
                                    statusLabel.visibility = View.VISIBLE
                                }
                            }
                        }
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = style.dp(10) },
                )
            }

            body.addView(
                statusLabel,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = style.dp(8) },
            )

            var busy = false
            lateinit var cancelBtn: TextView
            lateinit var saveBtn: TextView

            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                cancelBtn = style.button("取消") { if (!busy) dialog.dismiss() }
                saveBtn = style.button(if (feed == null) "订阅" else "保存", primary = true) {
                    if (busy) return@button
                    val url = input.text.toString().trim()
                    if (url.isEmpty()) {
                        statusLabel.text = "请输入订阅链接。"
                        statusLabel.visibility = View.VISIBLE
                        return@button
                    }
                    busy = true
                    saveBtn.text = "处理中…"
                    saveBtn.isEnabled = false
                    cancelBtn.isEnabled = false
                    onSave(url, selectedUid) { err ->
                        busy = false
                        if (err == null) {
                            dialog.dismiss()
                        } else {
                            saveBtn.text = if (feed == null) "订阅" else "保存"
                            saveBtn.isEnabled = true
                            cancelBtn.isEnabled = true
                            statusLabel.text = err
                            statusLabel.visibility = View.VISIBLE
                        }
                    }
                }
                addView(
                    cancelBtn,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = style.dp(8)
                    },
                )
                addView(
                    saveBtn,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
        }
    }

    fun showTimelineSourcesDialog(
        context: Context,
        style: EinkStyle,
        feeds: List<FeedMeta>,
        onToggleVisible: (FeedMeta, Boolean) -> Unit,
    ) {
        val sources = feeds.distinctBy { it.sourceId.ifBlank { it.id } }
            .sortedBy { it.name.lowercase(Locale.getDefault()) }
        val localState = sources.associate { it.id to it.visible }.toMutableMap()

        createFrameDialog(context, style, "在时间线中显示", maxWidthDp = 460) { dialog, body, _ ->
            val card = style.card(paddingDp = 10, borderDp = 1f)
            val boxes = mutableMapOf<String, CheckBox>()

            fun rebuild() {
                card.removeAllViews()
                boxes.clear()
                sources.forEachIndexed { idx, feed ->
                    if (idx > 0) card.addView(style.divider(1f, style.palette.hairline))
                    val checked = localState[feed.id] ?: feed.visible
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        val pv = style.dp(6)
                        setPadding(0, pv, 0, pv)
                        val cb = CheckBox(context).apply {
                            isChecked = checked
                            setOnCheckedChangeListener { _, isChecked ->
                                localState[feed.id] = isChecked
                                onToggleVisible(feed, isChecked)
                            }
                        }
                        boxes[feed.id] = cb
                        addView(cb)
                        addView(
                            style.label(feed.name, 14.5f, maxLines = 1),
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginStart = style.dp(6)
                            },
                        )
                        setOnClickListener { cb.toggle() }
                    }
                    card.addView(row)
                }
            }
            rebuild()
            body.addView(card)

            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(
                    style.button("全部显示") {
                        sources.forEach { feed ->
                            if (localState[feed.id] != true) {
                                localState[feed.id] = true
                                boxes[feed.id]?.isChecked = true
                            }
                        }
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = style.dp(8)
                    },
                )
                addView(
                    style.button("完成", primary = true) { dialog.dismiss() },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
        }
    }

    fun showManageFeedsDialog(
        context: Context,
        style: EinkStyle,
        feeds: List<FeedMeta>,
        onAdd: () -> Unit,
        onEdit: (FeedMeta) -> Unit,
    ) {
        createFrameDialog(context, style, "管理订阅", maxWidthDp = 480) { dialog, body, _ ->
            if (feeds.isEmpty()) {
                body.addView(style.label("暂无周表订阅。", 14f, color = style.palette.secondaryInk))
            } else {
                val card = style.card(paddingDp = 10, borderDp = 1f)
                feeds.forEachIndexed { idx, feed ->
                    if (idx > 0) card.addView(style.divider(1f, style.palette.hairline))
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = style.pressableDrawable(
                            style.palette.surface,
                            style.palette.pressedFill,
                            Color.TRANSPARENT,
                            0f,
                            4f,
                        )
                        val pv = style.dp(8)
                        setPadding(style.dp(4), pv, style.dp(4), pv)
                        val infoCol = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            val titleRow = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                addView(
                                    style.label(feed.name, 14.5f, bold = true, maxLines = 1),
                                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                                )
                                if (feed.warnings.isNotEmpty()) {
                                    addView(
                                        style.badge("${feed.warnings.size} 提示", inverted = false),
                                        LinearLayout.LayoutParams(
                                            ViewGroup.LayoutParams.WRAP_CONTENT,
                                            ViewGroup.LayoutParams.WRAP_CONTENT,
                                        ).apply { marginStart = style.dp(6) },
                                    )
                                }
                            }
                            addView(titleRow)
                            val sub = buildString {
                                if (!feed.visible) append("已隐藏 · ")
                                append(feed.url)
                            }
                            addView(
                                style.label(sub, 12f, color = style.palette.secondaryInk, maxLines = 1),
                                LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                ).apply { topMargin = style.dp(2) },
                            )
                        }
                        addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(
                            style.label("编辑 ›", 13f, bold = true),
                            LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            ).apply { marginStart = style.dp(8) },
                        )
                        setOnClickListener {
                            dialog.dismiss()
                            onEdit(feed)
                        }
                    }
                    card.addView(row)
                }
                body.addView(card)
            }

            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(
                    style.button("+ 导入订阅") {
                        dialog.dismiss()
                        onAdd()
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = style.dp(8)
                    },
                )
                addView(
                    style.button("完成", primary = true) { dialog.dismiss() },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
        }
    }

    fun showChannelScheduleDialog(
        context: Context,
        style: EinkStyle,
        channel: Channel,
        initialOffset: Int,
        initialTimeline: TimelineViewData,
        loadWeek: (Int, (TimelineViewData) -> Unit) -> Unit,
        onRefreshFeeds: ((TimelineViewData) -> Unit) -> Unit,
        onAddFeed: () -> Unit,
        onEditFeed: (FeedMeta) -> Unit,
    ) {
        var offset = initialOffset
        var timeline = initialTimeline
        var showPast = false

        createFrameDialog(context, style, "周表 · ${channel.room.displayName}", maxWidthDp = 540) { dialog, body, _ ->
            fun render() {
                body.removeAllViews()
                if (timeline.feeds.isEmpty()) {
                    body.addView(
                        style.emptyBox(
                            title = "这位 UP 主还没有周表",
                            description = "导入 ICS 订阅链接后，日程会显示在这里。",
                            actionLabel = "导入订阅",
                        ) {
                            dialog.dismiss()
                            onAddFeed()
                        },
                    )
                    return
                }

                // Week navigation row
                val weekRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val info = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(style.label(timeline.label, 16f, bold = true, tnum = true))
                        val cap = buildString {
                            if (timeline.year > 0) append("${timeline.year}年")
                            if (timeline.weekNumber > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("第 ${timeline.weekNumber} 周")
                            }
                            if (timeline.isCurrent) {
                                if (isNotEmpty()) append(" · ")
                                append("本周")
                            }
                        }
                        if (cap.isNotEmpty()) {
                            addView(style.label(cap, 12f, color = style.palette.secondaryInk, tnum = true))
                        }
                    }
                    addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(style.button("◀", compact = true, enabled = offset > -520) {
                        offset--
                        loadWeek(offset) { next -> timeline = next; render() }
                    })
                    addView(
                        style.button("本周", compact = true, enabled = offset != 0) {
                            offset = 0
                            loadWeek(0) { next -> timeline = next; render() }
                        },
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { marginStart = style.dp(4); marginEnd = style.dp(4) },
                    )
                    addView(style.button("▶", compact = true, enabled = offset < 520) {
                        offset++
                        loadWeek(offset) { next -> timeline = next; render() }
                    })
                }
                body.addView(weekRow)

                if (timeline.entries.isEmpty()) {
                    body.addView(
                        style.emptyBox("这一周暂无日程", "可以切换到其他周，或刷新订阅。"),
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = style.dp(10) },
                    )
                } else {
                    val entriesHost = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                    }
                    TimelineView.renderAgendaInto(
                        context = context,
                        style = style,
                        target = entriesHost,
                        entries = timeline.entries,
                        isCurrentWeek = timeline.isCurrent,
                        singleChannel = true,
                        showPast = showPast,
                        onTogglePast = { showPast = !showPast; render() },
                    )
                    body.addView(
                        entriesHost,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = style.dp(10) },
                    )
                }

                // Linked feeds
                body.addView(
                    style.label("已关联订阅", 13f, bold = true, color = style.palette.secondaryInk),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = style.dp(12); bottomMargin = style.dp(4) },
                )
                val feedCard = style.card(paddingDp = 10, borderDp = 1f)
                timeline.feeds.forEachIndexed { idx, feed ->
                    if (idx > 0) feedCard.addView(style.divider(1f, style.palette.hairline))
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        val pv = style.dp(6)
                        setPadding(0, pv, 0, pv)
                        val col = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(style.label(feed.name, 14f, bold = true, maxLines = 1))
                            addView(style.label(feed.url, 11.5f, color = style.palette.secondaryInk, maxLines = 1))
                        }
                        addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(style.label("编辑 ›", 12.5f, bold = true))
                        setOnClickListener {
                            dialog.dismiss()
                            onEditFeed(feed)
                        }
                    }
                    feedCard.addView(row)
                }
                body.addView(feedCard)
            }
            render()

            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                if (timeline.feeds.isNotEmpty()) {
                    addView(
                        style.button("刷新日程") {
                            onRefreshFeeds { next -> timeline = next; render() }
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = style.dp(8)
                        },
                    )
                }
                addView(
                    style.button("+ 导入订阅", primary = true) {
                        dialog.dismiss()
                        onAddFeed()
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
        }
    }

    fun showRulesDialog(
        context: Context,
        style: EinkStyle,
        initialAreas: List<LiveArea>,
        initialStation: Station,
        uid: Long?,
        onInherit: ((Station) -> Unit) -> Unit,
        onReset: ((Station) -> Unit) -> Unit,
        onSetRule: (group: Int?, subgroup: Int?, allowed: Boolean, done: (Station) -> Unit) -> Unit,
    ) {
        var station = initialStation
        var areas = availableAreas(initialAreas, station.channels)
        var expandedAreaId: Int? = null
        val channelName = uid?.let { id -> station.channels.firstOrNull { it.id == id }?.room?.displayName }
        val title = if (channelName != null) "提醒分区 · $channelName" else "全局提醒分区"

        var customMode = uid?.let { id ->
            station.channels.firstOrNull { it.id == id }?.categoryRules != null
        } ?: true

        createFrameDialog(context, style, title, maxWidthDp = 520) { _, body, _ ->
            fun render() {
                body.removeAllViews()
                val channel = uid?.let { id -> station.channels.firstOrNull { it.id == id } }
                val globalRules = station.preferences.effectiveRules
                val activeRules = if (channel != null) channel.categoryRules ?: globalRules else globalRules
                val showEditor = uid == null || customMode

                if (uid != null) {
                    val seg = style.segmentedControl(
                        tabs = listOf("跟随全局", "自定义分区"),
                        selectedIndex = if (customMode) 1 else 0,
                    ) { idx ->
                        if (idx == 0) {
                            customMode = false
                            if (channel?.categoryRules != null) {
                                onInherit { updated ->
                                    station = updated
                                    areas = availableAreas(areas, updated.channels)
                                    render()
                                }
                            } else {
                                render()
                            }
                        } else {
                            customMode = true
                            render()
                        }
                    }
                    body.addView(seg)
                    val tip = if (customMode) {
                        "自定义分区只覆盖全局分区选择；仍受全局通知和此 UP 主开播提醒开关控制。"
                    } else {
                        "此 UP 主当前使用全局分区规则。"
                    }
                    body.addView(
                        style.label(tip, 12f, color = style.palette.secondaryInk),
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { topMargin = style.dp(8) },
                    )
                }

                if (!showEditor) return

                val topActionRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(
                        style.label(
                            "点按一级分区名称展开二级分区；切换一级分区会重置其下二级分区。",
                            12f,
                            color = style.palette.secondaryInk,
                        ),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = style.dp(8)
                        },
                    )
                    addView(
                        style.button(
                            "全部开启",
                            compact = true,
                            enabled = activeRules != CategoryRules(),
                        ) {
                            onReset { updated ->
                                station = updated
                                areas = availableAreas(areas, updated.channels)
                                render()
                            }
                        },
                    )
                }
                body.addView(
                    topActionRow,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = style.dp(8); bottomMargin = style.dp(8) },
                )

                val card = style.card(paddingDp = 10, borderDp = 1f)
                val defaultRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val pv = style.dp(4)
                    setPadding(0, pv, 0, pv)
                    addView(
                        style.label("其他分区默认提醒", 14.5f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    addView(
                        style.switchWidget(activeRules.defaultAllowed) { allowed ->
                            onSetRule(null, null, allowed) { updated ->
                                station = updated
                                render()
                            }
                        },
                    )
                }
                card.addView(defaultRow)

                areas.forEach { area ->
                    card.addView(style.divider(1f, style.palette.hairline))
                    val groupAllowed = activeRules.allows(area.id)
                    val hasOverrides = activeRules.hasSubgroupOverrides(area)
                    val expanded = expandedAreaId == area.id

                    val areaRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        val pv = style.dp(6)
                        setPadding(0, pv, 0, pv)

                        val nameCol = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            if (area.children.isNotEmpty()) {
                                addView(
                                    style.label(if (expanded) "▼ " else "▶ ", 12f),
                                )
                            }
                            addView(
                                style.label(area.name, 14.5f, maxLines = 1),
                                LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                ),
                            )
                            if (hasOverrides) {
                                addView(
                                    style.badge("含自定义", inverted = false),
                                    LinearLayout.LayoutParams(
                                        ViewGroup.LayoutParams.WRAP_CONTENT,
                                        ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ).apply { marginStart = style.dp(6) },
                                )
                            }
                            if (area.children.isNotEmpty()) {
                                setOnClickListener {
                                    expandedAreaId = if (expanded) null else area.id
                                    render()
                                }
                            }
                        }
                        addView(nameCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(
                            style.switchWidget(groupAllowed) { allowed ->
                                onSetRule(area.id, null, allowed) { updated ->
                                    station = updated
                                    render()
                                }
                            },
                        )
                    }
                    card.addView(areaRow)

                    if (expanded && area.children.isNotEmpty()) {
                        val subList = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(style.dp(18), 0, 0, style.dp(4))
                        }
                        area.children.forEach { child ->
                            val childAllowed = activeRules.allows(area.id, child.id)
                            val subRow = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                val pv = style.dp(3)
                                setPadding(0, pv, 0, pv)
                                val cb = CheckBox(context).apply {
                                    isChecked = childAllowed
                                    setOnCheckedChangeListener { _, checked ->
                                        onSetRule(area.id, child.id, checked) { updated ->
                                            station = updated
                                            render()
                                        }
                                    }
                                }
                                addView(cb)
                                addView(
                                    style.label(child.name, 13.5f, color = style.palette.secondaryInk),
                                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                        marginStart = style.dp(4)
                                    },
                                )
                                setOnClickListener { cb.toggle() }
                            }
                            subList.addView(subRow)
                        }
                        card.addView(subList)
                    }
                }
                body.addView(card)
            }
            render()
            null
        }
    }
}
