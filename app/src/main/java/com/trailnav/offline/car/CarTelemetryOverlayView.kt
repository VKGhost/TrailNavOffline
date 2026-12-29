package com.trailnav.offline.car

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.trailnav.offline.data.model.AppSettings
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.ui.FormatUtils
import kotlin.math.abs

/**
 * Pure, JVM-testable geometry result describing how [CarTelemetryOverlayView] should be
 * scaled and horizontally centered inside Android Auto's unobscured safe window so it is
 * never cut off on any screen resolution, aspect ratio, or Coolwalk split-screen layout.
 */
data class CarBarLayoutSpec(
    val leftMarginPx: Int,
    val bottomMarginPx: Int,
    val maxWidthPx: Int,
    val scale: Float,
    val hideDividers: Boolean,
    val compactMetrics: Boolean
)

/**
 * Large, driver-readable native Android HUD bar rendered directly on the Android Auto
 * MapLibre Presentation surface (SPEED • ELEV • HDG • GNSS + REC badge), dynamically
 * scaled and pixel-centered inside Android Auto's unobscured visibleArea / stableArea
 * so it is never cut off on any display size or Coolwalk window layout.
 */
class CarTelemetryOverlayView(context: Context) : LinearLayout(context) {

    private val speedPill: LinearLayout
    private val speedValueView: TextView
    private val speedUnitView: TextView
    private val elevColumn: LinearLayout
    private val elevLabelView: TextView
    private val elevValueView: TextView
    private val elevUnitView: TextView
    private val hdgColumn: LinearLayout
    private val hdgLabelView: TextView
    private val hdgValueView: TextView
    private val gnssColumn: LinearLayout
    private val gnssLabelView: TextView
    private val gnssValueView: TextView
    private val recBadgeView: TextView
    private val dividers = mutableListOf<View>()

    private var currentScale: Float = 1.0f
    private var currentHideDividers: Boolean = false
    private var currentCompactMetrics: Boolean = false

    private var lastVisibleArea: Rect? = null
    private var lastStableArea: Rect? = null
    private var lastRootWidth: Int = 0
    private var lastRootHeight: Int = 0

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(dp(18), dp(10), dp(18), dp(10))

        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(Color.parseColor("#EB0D1117"))
            setStroke(dp(2f), Color.parseColor("#485360"))
        }

        // 1. Highlighted Speedometer Pill (matches phone DrivingModeHud)
        speedPill = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(4), dp(14), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#FF161B22"))
                setStroke(dp(1.8f), COLOR_AMBER)
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        speedValueView = TextView(context).apply {
            text = "0.0"
            setTextColor(COLOR_AMBER)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            setTypeface(Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 1
        }
        speedUnitView = TextView(context).apply {
            text = "KM/H"
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 1
        }
        speedPill.addView(speedValueView)
        speedPill.addView(speedUnitView)
        addView(speedPill)

        addDivider()

        // 2. ELEV
        val elevRefs = addMetricColumn(
            label = "ELEV",
            labelColor = COLOR_TEXT_SECONDARY,
            valueColor = COLOR_LIME,
            valueSizeSp = 24f,
            unitSizeSp = 14f,
            withUnit = true
        )
        elevColumn = elevRefs.container
        elevLabelView = elevRefs.labelView
        elevValueView = elevRefs.valueView
        elevUnitView = elevRefs.unitView!!

        addDivider()

        // 3. HDG
        val hdgRefs = addMetricColumn(
            label = "HDG",
            labelColor = COLOR_TEXT_SECONDARY,
            valueColor = COLOR_CYAN,
            valueSizeSp = 22f,
            unitSizeSp = 13f,
            withUnit = false
        )
        hdgColumn = hdgRefs.container
        hdgLabelView = hdgRefs.labelView
        hdgValueView = hdgRefs.valueView

        addDivider()

        // 4. GNSS
        val gnssRefs = addMetricColumn(
            label = "GNSS",
            labelColor = COLOR_LIME,
            valueColor = COLOR_TEXT_PRIMARY,
            valueSizeSp = 22f,
            unitSizeSp = 13f,
            withUnit = false
        )
        gnssColumn = gnssRefs.container
        gnssLabelView = gnssRefs.labelView
        gnssValueView = gnssRefs.valueView

        // 5. Optional REC badge (only visible while recording GPX track)
        recBadgeView = TextView(context).apply {
            text = "● REC"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(COLOR_RED)
            }
            visibility = View.GONE
            maxLines = 1
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(12)
            }
        }
        addView(recBadgeView)
    }

    fun update(telemetry: TelemetryState, settings: AppSettings) {
        val (speedVal, speedUnit) = FormatUtils.formatSpeed(telemetry.speedMps, settings.unitSystem)
        val (elevVal, elevUnit) = FormatUtils.formatElevation(telemetry.altitudeMeters, settings.unitSystem)
        val hdgText = FormatUtils.formatHeadingCardinal(telemetry.bearingDegrees)
        val accText = FormatUtils.formatAccuracy(telemetry.accuracyMeters, settings.unitSystem)

        speedValueView.text = speedVal
        speedUnitView.text = speedUnit.uppercase()

        elevValueView.text = elevVal
        elevUnitView.text = elevUnit

        hdgValueView.text = hdgText

        gnssLabelView.text = if (telemetry.hasFix) "GNSS" else "NO FIX"
        gnssLabelView.setTextColor(if (telemetry.hasFix) COLOR_LIME else COLOR_RED)
        gnssValueView.text = accText

        if (telemetry.isRecording) {
            val dist = FormatUtils.formatDistance(telemetry.recordedDistanceMeters, settings.unitSystem)
            recBadgeView.text = "● REC $dist"
            recBadgeView.visibility = View.VISIBLE
        } else {
            recBadgeView.visibility = View.GONE
        }

        // Re-center dynamically whenever text width or REC badge visibility changes
        if (lastRootWidth > 0 && lastRootHeight > 0) {
            repositionInSafeArea()
        }
    }

    /**
     * Positions and scales the telemetry bar to sit centered horizontally at the bottom of
     * Android Auto's unobscured safe window (visibleArea intersected with stableArea when valid)
     * so it is never cut off on any head unit screen size or Coolwalk window layout.
     */
    fun applySafeAreas(
        visibleArea: Rect?,
        stableArea: Rect?,
        rootWidth: Int,
        rootHeight: Int
    ) {
        lastVisibleArea = visibleArea?.let { Rect(it) }
        lastStableArea = stableArea?.let { Rect(it) }
        if (rootWidth > 0) lastRootWidth = rootWidth
        if (rootHeight > 0) lastRootHeight = rootHeight
        if (lastRootWidth > 0 && lastRootHeight > 0) {
            repositionInSafeArea()
        }
    }

    fun applyVisibleArea(visibleArea: Rect?, rootWidth: Int, rootHeight: Int) {
        applySafeAreas(visibleArea, lastStableArea, rootWidth, rootHeight)
    }

    @SuppressLint("RtlHardcoded")
    private fun repositionInSafeArea() {
        val rootW = lastRootWidth
        val rootH = lastRootHeight
        if (rootW <= 0 || rootH <= 0) return

        val marginPx = dp(10)

        // Measure natural 1.0x bar dimensions accurately before fitting to the safe area
        if (abs(currentScale - 1.0f) > 0.01f || currentHideDividers || currentCompactMetrics) {
            applySizing(scale = 1.0f, hideDividers = false, compactMetrics = false)
        }
        val unspec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        measure(unspec, unspec)
        val naturalW = measuredWidth.coerceAtLeast(1)
        val naturalH = measuredHeight.coerceAtLeast(1)

        val safeRect = resolveSafeRect(lastVisibleArea, lastStableArea, rootW, rootH)
        val spec = computeCenteredBarLayout(
            safeLeft = safeRect.left,
            safeTop = safeRect.top,
            safeRight = safeRect.right,
            safeBottom = safeRect.bottom,
            rootWidth = rootW,
            rootHeight = rootH,
            naturalBarWidthPx = naturalW,
            naturalBarHeightPx = naturalH,
            marginPx = marginPx
        )

        applySizing(
            scale = spec.scale,
            hideDividers = spec.hideDividers,
            compactMetrics = spec.compactMetrics
        )

        // Re-measure at the chosen responsive scale to obtain exact pixel width for centering
        measure(
            MeasureSpec.makeMeasureSpec(spec.maxWidthPx, MeasureSpec.AT_MOST),
            unspec
        )
        val finalWidth = measuredWidth.coerceAtMost(spec.maxWidthPx).coerceAtLeast(1)
        val safeW = (safeRect.right - safeRect.left).coerceAtLeast(1)
        val minLeft = (safeRect.left + marginPx).coerceAtMost(safeRect.right - finalWidth)
        val maxLeft = (safeRect.right - finalWidth - marginPx).coerceAtLeast(safeRect.left)
        val centeredLeft = (safeRect.left + (safeW - finalWidth) / 2)
            .coerceIn(minLeft.coerceAtMost(maxLeft), maxLeft)

        val lp = (layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(finalWidth, FrameLayout.LayoutParams.WRAP_CONTENT)
        lp.width = finalWidth
        lp.height = FrameLayout.LayoutParams.WRAP_CONTENT
        // Use explicit Gravity.BOTTOM | Gravity.LEFT so leftMargin is exact X from surface left
        lp.gravity = Gravity.BOTTOM or Gravity.LEFT
        lp.leftMargin = centeredLeft.coerceAtLeast(0)
        lp.rightMargin = 0
        lp.bottomMargin = spec.bottomMarginPx.coerceAtLeast(marginPx)
        lp.topMargin = safeRect.top.coerceAtLeast(0)
        layoutParams = lp
    }

    private fun applySizing(scale: Float, hideDividers: Boolean, compactMetrics: Boolean) {
        currentScale = scale
        currentHideDividers = hideDividers
        currentCompactMetrics = compactMetrics

        val padH = dp((16 * scale).toInt().coerceAtLeast(6))
        val padV = dp((8 * scale).toInt().coerceAtLeast(4))
        setPadding(padH, padV, padH, padV)

        speedPill.setPadding(
            dp((12 * scale).toInt().coerceAtLeast(5)),
            dp((3 * scale).toInt().coerceAtLeast(2)),
            dp((12 * scale).toInt().coerceAtLeast(5)),
            dp((3 * scale).toInt().coerceAtLeast(2))
        )

        speedValueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f * scale)
        speedUnitView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * scale)

        elevLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * scale)
        elevValueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f * scale)
        elevUnitView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * scale)

        hdgLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * scale)
        hdgValueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * scale)

        gnssLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * scale)
        gnssValueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * scale)

        recBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * scale)
        recBadgeView.setPadding(
            dp((8 * scale).toInt().coerceAtLeast(4)),
            dp((4 * scale).toInt().coerceAtLeast(2)),
            dp((8 * scale).toInt().coerceAtLeast(4)),
            dp((4 * scale).toInt().coerceAtLeast(2))
        )
        (recBadgeView.layoutParams as? LayoutParams)?.marginStart = dp((10 * scale).toInt().coerceAtLeast(4))

        // On ultra-narrow Coolwalk dashboard tiles, hide ELEV to guarantee SPEED + HDG + GNSS never clip
        elevColumn.visibility = if (compactMetrics) View.GONE else View.VISIBLE

        val colGap = dp((12 * scale).toInt().coerceAtLeast(5))
        val divHeight = dp((36 * scale).toInt().coerceAtLeast(18))
        dividers.forEachIndexed { idx, d ->
            val hidden = hideDividers || (compactMetrics && idx == 0)
            d.visibility = if (hidden) View.GONE else View.VISIBLE
            d.layoutParams = LayoutParams(dp(1.5f).coerceAtLeast(1), divHeight).apply {
                marginStart = colGap
                marginEnd = colGap
            }
        }
        if (hideDividers) {
            val tightGap = dp((8 * scale).toInt().coerceAtLeast(4))
            (elevColumn.layoutParams as? LayoutParams)?.marginStart = tightGap
            (hdgColumn.layoutParams as? LayoutParams)?.marginStart = tightGap
            (gnssColumn.layoutParams as? LayoutParams)?.marginStart = tightGap
        } else {
            (elevColumn.layoutParams as? LayoutParams)?.marginStart = 0
            (hdgColumn.layoutParams as? LayoutParams)?.marginStart = 0
            (gnssColumn.layoutParams as? LayoutParams)?.marginStart = 0
        }
    }

    private data class MetricRefs(
        val container: LinearLayout,
        val labelView: TextView,
        val valueView: TextView,
        val unitView: TextView?
    )

    private fun addMetricColumn(
        label: String,
        labelColor: Int,
        valueColor: Int,
        valueSizeSp: Float,
        unitSizeSp: Float,
        withUnit: Boolean
    ): MetricRefs {
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val labelTv = TextView(context).apply {
            text = label
            setTextColor(labelColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 1
        }
        col.addView(labelTv)

        val valueRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(2), 0, 0)
        }

        val valueTv = TextView(context).apply {
            text = "--"
            setTextColor(valueColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, valueSizeSp)
            setTypeface(Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        valueRow.addView(valueTv)

        var unitTv: TextView? = null
        if (withUnit) {
            unitTv = TextView(context).apply {
                text = ""
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, unitSizeSp)
                setTypeface(Typeface.DEFAULT_BOLD)
                includeFontPadding = false
                maxLines = 1
                setPadding(dp(3), 0, 0, dp(2))
            }
            valueRow.addView(unitTv)
        }

        col.addView(valueRow)
        addView(col)
        return MetricRefs(col, labelTv, valueTv, unitTv)
    }

    private fun addDivider() {
        val divider = View(context).apply {
            setBackgroundColor(Color.parseColor("#3E4854"))
            layoutParams = LayoutParams(dp(1.5f).coerceAtLeast(1), dp(36)).apply {
                marginStart = dp(12)
                marginEnd = dp(12)
            }
        }
        dividers.add(divider)
        addView(divider)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

    companion object {
        private val COLOR_AMBER = Color.parseColor("#FFB300")
        private val COLOR_LIME = Color.parseColor("#76FF03")
        private val COLOR_CYAN = Color.parseColor("#00E5FF")
        private val COLOR_RED = Color.parseColor("#FF3D00")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F0F6FC")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#9BA6B2")

        /**
         * Resolves the safest unobscured screen rect from Android Auto's [visibleArea] and
         * [stableArea], clamped strictly inside `[0, 0, rootWidth, rootHeight]`.
         */
        fun resolveSafeRect(
            visibleArea: Rect?,
            stableArea: Rect?,
            rootWidth: Int,
            rootHeight: Int
        ): Rect {
            val full = Rect(0, 0, rootWidth.coerceAtLeast(1), rootHeight.coerceAtLeast(1))
            val clampedVisible = visibleArea?.takeIf { !it.isEmpty }?.let { r ->
                Rect(
                    r.left.coerceIn(0, full.right),
                    r.top.coerceIn(0, full.bottom),
                    r.right.coerceIn(0, full.right),
                    r.bottom.coerceIn(0, full.bottom)
                )
            }?.takeIf { it.width() >= 100 && it.height() >= 60 }

            val clampedStable = stableArea?.takeIf { !it.isEmpty }?.let { r ->
                Rect(
                    r.left.coerceIn(0, full.right),
                    r.top.coerceIn(0, full.bottom),
                    r.right.coerceIn(0, full.right),
                    r.bottom.coerceIn(0, full.bottom)
                )
            }?.takeIf { it.width() >= 100 && it.height() >= 60 }

            if (clampedVisible != null && clampedStable != null) {
                val intersected = Rect(
                    maxOf(clampedVisible.left, clampedStable.left),
                    maxOf(clampedVisible.top, clampedStable.top),
                    minOf(clampedVisible.right, clampedStable.right),
                    minOf(clampedVisible.bottom, clampedStable.bottom)
                )
                if (intersected.width() >= 160 && intersected.height() >= 80) {
                    return intersected
                }
            }
            return clampedVisible ?: clampedStable ?: full
        }

        /**
         * Pure layout calculation that guarantees the telemetry bar fits inside the safe rect
         * without horizontal or vertical clipping and is horizontally centered within it.
         */
        fun computeCenteredBarLayout(
            safeLeft: Int,
            safeTop: Int,
            safeRight: Int,
            safeBottom: Int,
            rootWidth: Int,
            rootHeight: Int,
            naturalBarWidthPx: Int,
            naturalBarHeightPx: Int,
            marginPx: Int
        ): CarBarLayoutSpec {
            val safeW = (safeRight - safeLeft).coerceAtLeast(1)
            val safeH = (safeBottom - safeTop).coerceAtLeast(1)
            val maxWidthPx = (safeW - marginPx * 2).coerceAtLeast(120).coerceAtMost(safeW)
            val maxHeightPx = ((safeH - marginPx * 2) * 0.28f).toInt().coerceAtLeast(44)

            val widthRatio = if (naturalBarWidthPx > 0) {
                maxWidthPx.toFloat() / naturalBarWidthPx.toFloat()
            } else {
                1.0f
            }
            val heightRatio = if (naturalBarHeightPx > 0) {
                maxHeightPx.toFloat() / naturalBarHeightPx.toFloat()
            } else {
                1.0f
            }
            val scale = minOf(1.0f, widthRatio, heightRatio).coerceIn(0.52f, 1.0f)
            val hideDividers = widthRatio < 0.80f
            val compactMetrics = widthRatio < 0.58f

            val estimatedW = (naturalBarWidthPx * scale).toInt().coerceAtMost(maxWidthPx)
            val minLeft = (safeLeft + marginPx).coerceAtMost(safeRight - estimatedW)
            val maxLeft = (safeRight - estimatedW - marginPx).coerceAtLeast(safeLeft)
            val leftMarginPx = (safeLeft + (safeW - estimatedW) / 2)
                .coerceIn(minLeft.coerceAtMost(maxLeft), maxLeft)
                .coerceAtLeast(0)
            val bottomMarginPx = (rootHeight - safeBottom).coerceAtLeast(0) + marginPx

            return CarBarLayoutSpec(
                leftMarginPx = leftMarginPx,
                bottomMarginPx = bottomMarginPx,
                maxWidthPx = maxWidthPx,
                scale = scale,
                hideDividers = hideDividers,
                compactMetrics = compactMetrics
            )
        }
    }
}
