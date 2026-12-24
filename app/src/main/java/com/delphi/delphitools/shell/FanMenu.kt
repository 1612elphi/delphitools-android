package com.delphi.delphitools.shell

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Looks3
import androidx.compose.material.icons.filled.LooksOne
import androidx.compose.material.icons.filled.LooksTwo
import androidx.compose.material.icons.outlined.Looks3
import androidx.compose.material.icons.outlined.LooksOne
import androidx.compose.material.icons.outlined.LooksTwo
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.lerp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.DelphiDark
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// dt-ios Shell/FanMenu.swift FanMenuView: the column for a bottom bar, the wheel for a side bar
private val columnRadius = 2000.dp
private val columnSpacing = 30.dp
private val wheelPadding = 24.dp
private val arcSpacing = 26.dp
private val wheelLightMargin = 8.dp
private const val LIGHT_FEATHER = 1.35f

// long names keep label room
private val lightLimit = 150.dp
private const val EDGE_FADE = 8f * PI.toFloat() / 180f
private const val LAMP_DELAY = 0.18f
private const val LAMP_RISE = 0.1f
private const val SELECTION_SHARE = 0.55f
private const val INFO_SHARE = 0.4f
private val besideWidth = 700.dp
private val flyIn = 80.dp
private const val EDGE_FADE_ROWS = 2.5f
private val columnLightMargin = 20.dp
private val columnLightFeather = 7.dp
private const val SELECTED_GAP = 0.6f
private const val SCRIM = 0.9f
private const val DARKEN = 0.12f
private const val LAMP_HOLD = 0.16f
private const val LAMP_SETTLE = 0.45f
private val symbolSlot = 34.dp
private val rowHeight = 40.dp
private val selectedSlide = 14.dp
private val selectedTextGap = 12.dp
private const val FOCUS_STEPS = 12
private const val DIM_PER_SPOKE = 0.09f
private const val DIM_FLOOR = 0.2f
private const val FRICTION = 6.5f
private const val FLING_CARRY = 0.55f
private const val FLING_LIMIT = 20f
private const val CATCH_SPEED = 4f
private val screenMargin = 12.dp
private const val FLY_DURATION = 0.34f
private const val FLY_STAGGER = 0.022f
private const val FOLD_DURATION = 0.16f
private const val FADE_DURATION = 0.16f
private const val FADE_STAGGER = 0.015f
private const val FADE_REACH = 10f
private const val PICK_HOLD = FADE_REACH * FADE_STAGGER + 0.06f
private const val MAX_ANGLE = 85f * Math.PI.toFloat() / 180f

private val bracketGap = 18.dp
private val bracketRoom = bracketGap + bracketNameDepth + 10.dp

// share of a spoke
private const val BRACKET_INSET = 0.42f
private const val OTHER_GROUP_DIM = 0.55f
private const val HOLD_MS = 140L
private const val FOLD_RATE = 17f
private val rowSpacing = 44.dp
private val besideExtra = 50.dp
private val leastTravel = 16.dp
private val selectedInset = 14.dp

private val restStyle = CanonText.bodyMedium
private val kicker = CanonText.captionSemibold.copy(letterSpacing = 1.4.sp)

/** A blank header, a tool, a running workflow's leg (`leg` its index) or the workflow's exit, in fan order. */
private class FanEntry(val tool: Tool? = null, val leg: Int? = null, val exits: Boolean = false) {
    val isHeader get() = tool == null && !exits
    val name get() = if (exits) "Exit workflow" else tool?.name
    val icon @Composable get() = if (exits) pencil(R.drawable.pencil_x) else leg?.let { legIcon(it, WorkflowRun.step) } ?: tool?.icon?.let { pencil(it) }
}

/** The wheel's entries in [groups], each a header and its run. */
private class FanEntries(sections: List<Triple<String, Int, List<FanEntry>>>) {
    val all: List<FanEntry>
    val groups: List<FanGroup>
    private val groupOf: List<Int>

    init {
        val entries = mutableListOf<FanEntry>()
        groups = sections.map { (title, icon, run) ->
            FanGroup(title, icon, header = entries.size, last = entries.size + run.size).also {
                entries += FanEntry()
                entries += run
            }
        }
        all = entries
        groupOf = groups.flatMapIndexed { index, group -> List(group.last - group.header + 1) { index } }
    }

    fun wrapped(index: Int) = index.mod(all.size)

    fun groupAt(index: Int) = groupOf[index]

    fun nearestTool(value: Float): Float {
        val index = value.roundToInt()
        return if (all[wrapped(index)].isHeader) index + 1f else index.toFloat()
    }

    /** The last tool of a group, on the turn of the wheel nearest to [position]: its other tools fill the room above. */
    fun landing(group: Int, position: Float): Float {
        val run = groups[group].first..groups[group].last
        val target = run.lastOrNull { all[it].tool != null } ?: run.first
        return position + (target - position).IEEErem(all.size.toFloat())
    }

    /** Up-positive offsets from the selection of a group's first and last entry, on the turn nearest to it. */
    fun offsets(group: Int, position: Float): Pair<Float, Float> {
        val run = groups[group]
        val offset = (position - (run.first + run.last) / 2f).IEEErem(all.size.toFloat())
        val half = (run.last - run.first) / 2f
        return offset + half to offset - half
    }
}

/** A workflow leg's symbol: a tick once passed, its number filled on the current step. */
@Composable
internal fun legIcon(leg: Int, step: Int): ImageVector = when {
    leg < step -> pencil(R.drawable.pencil_circle_check)
    leg == step -> listOf(Icons.Filled.LooksOne, Icons.Filled.LooksTwo, Icons.Filled.Looks3)[leg.coerceAtMost(2)]
    else -> listOf(Icons.Outlined.LooksOne, Icons.Outlined.LooksTwo, Icons.Outlined.Looks3)[leg.coerceAtMost(2)]
}

private fun fanEntries(order: List<ToolCategory>): FanEntries {
    val legs = WorkflowRun.workflow?.let { workflow ->
        Triple(workflowsTool.name, workflowsTool.icon, workflow.tools.mapIndexed { index, tool -> FanEntry(tool, leg = index) } + FanEntry(exits = true))
    }
    return FanEntries(listOfNotNull(legs) + shownCategories(order).map { (category, members) -> Triple(category.title, category.icon, members.map { FanEntry(it) }) })
}

private fun pick(entry: FanEntry, onOpen: (Tool) -> Unit) = when {
    entry.exits -> WorkflowRun.exit()
    entry.leg != null -> WorkflowRun.goTo(entry.leg)
    else -> entry.tool?.let(onOpen) ?: Unit
}

private fun easeOutBack(t: Float): Float {
    val x = t.coerceIn(0f, 1f) - 1f
    val overshoot = 1.9f
    return x * x * ((overshoot + 1) * x + overshoot) + 1
}

private fun easeIn(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x
}

@Stable
private class FanState(start: Float, private val entries: FanEntries) {
    // unbounded; index modulo entry count
    var position by mutableFloatStateOf(start)
    // seconds since the fan opened or began closing
    var clock by mutableFloatStateOf(0f)
    var settling by mutableStateOf(false)
    var closing by mutableStateOf(false)
    var picked by mutableStateOf<Int?>(null)
    // back gesture progress while the fan is still open
    var back by mutableFloatStateOf(0f)
    var velocity = 0f
    var snapTarget: Float? = null

    // 0 open, 1 category stack
    var fold by mutableFloatStateOf(0f)
    var foldDrag by mutableStateOf<FanFoldDrag?>(null)
        private set

    // angle of the stack's first row
    var topRow = 0f
        private set

    val closeDuration get() = if (picked == null) FOLD_DURATION else PICK_HOLD + FADE_DURATION
    private val foldTarget get() = if (foldDrag == null) 0f else 1f
    val busy get() = closing || settling || fold != foldTarget || clock < entries.all.size / 2f * FLY_STAGGER + FLY_DURATION
    val selected get() = entries.wrapped(entries.nearestTool(position).toInt())

    // `folded`: the share of the fold a back gesture already drew
    fun dismiss(index: Int? = null, folded: Float = 0f) {
        if (closing) return
        settling = false
        closing = true
        picked = index
        clock = folded * FOLD_DURATION
    }

    fun beginFold(drag: FanFoldDrag, topRow: Float) {
        settling = false
        snapTarget = null
        velocity = 0f
        this.topRow = topRow
        foldDrag = drag
        if (!ValueAnimator.areAnimatorsEnabled()) fold = 1f
    }

    fun moveFold(to: Float) {
        val group = foldDrag?.move(to) ?: return
        if (group != entries.groupAt(selected)) position = entries.landing(group, position)
    }

    fun endFold() {
        foldDrag = null
        if (!ValueAnimator.areAnimatorsEnabled()) fold = 0f
    }

    fun land(group: Int) {
        velocity = 0f
        snapTarget = entries.landing(group, position)
        settling = true
    }

    fun advance(elapsed: Float) {
        clock += elapsed
        if (fold != foldTarget) {
            fold += (foldTarget - fold) * min(1f, elapsed * FOLD_RATE)
            if (abs(foldTarget - fold) < 0.004f) fold = foldTarget
        }
        if (!settling) return
        val target = snapTarget
        if (target != null) {
            val remaining = target - position
            if (abs(remaining) < 0.002f) {
                position = target
                settling = false
            } else {
                position += remaining * min(1f, elapsed * 14f)
            }
        } else {
            position += velocity * elapsed
            velocity *= exp(-FRICTION * elapsed)
            if (abs(velocity) < CATCH_SPEED) snapTarget = entries.nearestTool(position)
        }
    }
}

/** The fan over the whole window; `item` is the pill's frame in window pixels, `vertical` when it sits in a side bar. */
@Composable
internal fun FanMenu(item: Rect, vertical: Boolean, current: Tool?, onOpen: (Tool) -> Unit, onDismissed: () -> Unit) {
    val context = LocalContext.current
    val talkBack = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    // iOS: overrideUserInterfaceStyle = .dark
    CompositionLocalProvider(LocalDelphiColours provides DelphiDark) {
        val order = LocalShellStores.current.menuOrder
        val entries = remember { fanEntries(order) }
        if (talkBack) FanList(entries, onOpen, onDismissed) else FanWheel(entries, item, vertical, current, onOpen, onDismissed)
    }
}

/** TalkBack: the fan's entries as a plain list. */
@Composable
private fun FanList(entries: FanEntries, onOpen: (Tool) -> Unit, onDismissed: () -> Unit) {
    val c = DelphiDark
    var back by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    PredictiveBackHandler { events ->
        try {
            events.collect { back = it.progress }
            onDismissed()
        } catch (cancelled: CancellationException) {
            scope.launch { animate(back, 0f, animationSpec = spring()) { value, _ -> back = value } }
            throw cancelled
        }
    }
    LazyColumn(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - back }
            .background(Color.Black.copy(alpha = SCRIM)),
        contentPadding = WindowInsets.safeDrawing.asPaddingValues(),
    ) {
        item { CanonButton("Close", Modifier.padding(16.dp), kind = CanonButtonKind.Secondary, onClick = onDismissed) }
        entries.all.forEachIndexed { index, entry ->
            item {
                if (entry.isHeader) {
                    Text(
                        entries.groups[entries.groupAt(index)].title.uppercase(),
                        style = kicker,
                        color = c.mutedForeground,
                        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp).semantics { heading() },
                    )
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .canonClickable {
                                pick(entry, onOpen)
                                onDismissed()
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        entry.icon?.let { Icon(it, contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp)) }
                        Text(entry.name.orEmpty(), style = restStyle, color = c.foreground)
                    }
                }
            }
        }
    }
}

@Composable
private fun FanWheel(entries: FanEntries, item: Rect, vertical: Boolean, current: Tool?, onOpen: (Tool) -> Unit, onDismissed: () -> Unit) {
    val c = DelphiDark
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val dismissed by rememberUpdatedState(onDismissed)
    val state = remember {
        FanState(entries.all.indexOfFirst { it.tool != null && it.tool.id == current?.id }.takeIf { it >= 0 }?.toFloat() ?: 1f, entries)
    }
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled = !state.closing) { events ->
        try {
            events.collect { state.back = it.progress }
            state.dismiss(folded = state.back)
        } catch (cancelled: CancellationException) {
            scope.launch { animate(state.back, 0f, animationSpec = spring()) { value, _ -> state.back = value } }
            throw cancelled
        }
    }

    LaunchedEffect(state) {
        var last = withFrameNanos { it }
        while (true) {
            if (!state.busy) {
                snapshotFlow { state.busy }.first { it }
                last = withFrameNanos { it }
            }
            val now = withFrameNanos { it }
            state.advance(((now - last) / 1e9f).coerceAtMost(0.05f))
            last = now
            if (state.closing && state.clock >= state.closeDuration) {
                dismissed()
                return@LaunchedEffect
            }
        }
    }

    LaunchedEffect(state) {
        snapshotFlow { state.selected }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    }

    val lamp = remember {
        val direction = Random.nextFloat() * 2f * Math.PI.toFloat()
        val distance = with(density) { (14 + Random.nextFloat() * 18).dp.toPx() }
        floatArrayOf(cos(direction) * distance, sin(direction) * distance, 6f + Random.nextFloat() * 2.5f, 11f + Random.nextFloat() * 5f, 0.8f + Random.nextFloat() * 0.45f)
    }

    val measurer = rememberTextMeasurer()
    val names = entries.groups.map { group ->
        val icon = rememberVectorPainter(pencil(group.icon))
        remember(group.title, density) { BracketName(icon, measurer.measure(group.title, bracketStyle, maxLines = 1)) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val geometry = with(density) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            val column = !vertical
            val lightRadius = if (column) 0f else min(lightLimit.toPx(), (hypot(item.width, item.height) / 2 + wheelLightMargin.toPx()) * LIGHT_FEATHER)
            val r = if (column) columnRadius.toPx() else lightRadius + wheelPadding.toPx()
            val reach = r + symbolSlot.toPx()
            val beside = w > h || maxWidth >= besideWidth
            val side = if (item.center.x < w / 2) -1f else 1f
            var hub = item.center
            var top = screenMargin.toPx()
            var bottom = h - screenMargin.toPx()
            if (column) {
                val litHalf = item.height / 2 + (columnLightMargin + columnLightFeather * 2).toPx()
                // ponytail: assumes the bar item is at the bottom of the window, as on iOS
                top = if (beside) top + safe.calculateTopPadding().toPx() else h * INFO_SHARE
                bottom = max(top + 1, item.center.y - litHalf - 4.dp.toPx())
                hub = Offset(hub.x, top + (bottom - top) * SELECTION_SHARE)
            }
            var low = -asin(((bottom - hub.y) / reach).coerceIn(-1f, 1f))
            var high = asin(((hub.y - top) / reach).coerceIn(-1f, 1f))
            if (vertical) high = min(high, acos(min(1f, (item.width / 2 + 20.dp.toPx()) / reach)))
            low = max(low, -MAX_ANGLE)
            high = min(high, MAX_ANGLE)
            if (column) hub = Offset((if (side > 0) item.right else item.left) + side * r * cos(max(-low, high)), hub.y)
            val room = (if (side > 0) hub.x else w - hub.x) - screenMargin.toPx() - reach - bracketRoom.toPx()
            val step = (if (column) columnSpacing else arcSpacing).toPx() / r
            val type = remember(room, beside, this) { FanType.fit(max(60.dp.toPx(), room), if (beside) besideExtra.toPx() else 0f, this, measurer) }
            val ring = reach + type.length + (10.dp + bracketGap).toPx()
            val ringLow = max(low, -asin(((bottom - hub.y) / ring).coerceIn(-1f, 1f)))
            val ringHigh = min(high, asin(((hub.y - top) / ring).coerceIn(-1f, 1f)))
            FanGeometry(
                hub, min(low, high), max(low, high), step, r, side, column, beside, lightRadius, type, ring, min(ringLow, ringHigh), max(ringLow, ringHigh),
                rowStep = min(abs(ringHigh - ringLow) / entries.groups.size, rowSpacing.toPx() / ring),
            )
        }
        val labelLength = with(density) { geometry.type.length.toDp() } + 10.dp
        val labelPx = with(density) { labelLength.toPx() }
        val window = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val spokes = remember(geometry, window, density) { FanSpokes(state, entries, geometry, window, density) }

        // up positive, mirrored for a left-hand fan
        fun angleTo(point: Offset) = atan2(-(point.y - geometry.hub.y), -geometry.side * (point.x - geometry.hub.x))

        fun overItem(point: Offset) = with(density) {
            if (geometry.column) {
                item.inflate(8.dp.toPx()).contains(point)
            } else {
                hypot(point.x - geometry.hub.x, point.y - geometry.hub.y) < geometry.radius - 10.dp.toPx()
            }
        }

        fun entryIndex(point: Offset): Int? {
            val distance = hypot(point.x - geometry.hub.x, point.y - geometry.hub.y)
            val touched = angleTo(point)
            val slack = with(density) { 10.dp.toPx() }
            val reach = geometry.radius + with(density) { (symbolSlot + selectedSlide).toPx() } + labelPx
            if (overItem(point) || distance < geometry.radius - slack || distance > reach || touched !in geometry.low..geometry.high) return null
            val displaced = touched / geometry.step
            val offset = if (abs(displaced) >= 1 + SELECTED_GAP) displaced - SELECTED_GAP * sign(displaced) else displaced / (1 + SELECTED_GAP)
            return entries.wrapped((state.position - offset).roundToInt())
        }

        fun overBracket(point: Offset) = with(density) {
            val distance = hypot(point.x - geometry.hub.x, point.y - geometry.hub.y)
            !overItem(point) && distance > geometry.ring - (bracketTick + 6.dp).toPx() &&
                distance < geometry.ring + (bracketNameDepth + screenMargin).toPx() && angleTo(point) in geometry.ringLow..geometry.ringHigh
        }

        fun groupNear(angle: Float) = entries.groups.indices.minBy { group ->
            val (top, bottom) = entries.offsets(group, state.position)
            max(0f, max(angle - spokes.offsetAngle(top), spokes.offsetAngle(bottom) - angle))
        }

        // held category under the finger
        fun beginFold(angle: Float) {
            val group = entries.groupAt(state.selected)
            val count = entries.groups.size
            val row = geometry.rowStep
            val height = (count - 1) * row
            val topRow = min(geometry.ringHigh - row / 2, max(geometry.ringLow + row / 2 + height, angle + group * row))
            val least = min(row * 0.4f, with(density) { leastTravel.toPx() } / geometry.ring)
            state.beginFold(FanFoldDrag(group, -angle, first = -topRow, last = height - topRow, count, least), topRow)
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }

        fun scrimAlpha() = if (state.closing) 1f - (state.clock / state.closeDuration).coerceIn(0f, 1f) else (state.clock / DARKEN).coerceIn(0f, 1f) * (1f - state.back)
        val lampDelay = if (geometry.column) 0f else LAMP_DELAY
        fun wobble(): Offset {
            if (state.closing) return Offset.Zero
            val t = (state.clock - lampDelay) / LAMP_SETTLE
            if (t >= 1f) return Offset.Zero
            val s = max(0f, t - LAMP_HOLD) / (1 - LAMP_HOLD)
            val envelope = exp(-lamp[2] * s)
            return Offset(lamp[0] * envelope * cos(lamp[3] * s), lamp[1] * envelope * cos(lamp[3] * lamp[4] * s))
        }
        val hole = remember(item, density, geometry.column) { if (geometry.column) lightHole(item, density) else null }

        // ponytail: no dust motes drifting in the light
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(geometry) {
                    detectTapGestures { point ->
                        if (state.closing) return@detectTapGestures
                        val index = entryIndex(point)
                        when {
                            index == null -> state.dismiss()
                            !entries.all[index].isHeader -> {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                state.dismiss(index)
                                pick(entries.all[index], onOpen)
                            }
                        }
                    }
                }
                .pointerInput(geometry) {
                    val rowPx = columnSpacing.toPx()
                    var ignored = false
                    detectDragGestures(
                        onDragStart = { start ->
                            state.settling = false
                            state.snapTarget = null
                            state.velocity = 0f
                            // drags on the wheel's hub are noise
                            ignored = !geometry.column && overItem(start)
                        },
                        onDragEnd = {
                            state.velocity = (state.velocity * FLING_CARRY).coerceIn(-FLING_LIMIT, FLING_LIMIT)
                            state.settling = !state.closing
                        },
                        onDragCancel = { state.settling = !state.closing },
                    ) { change, drag ->
                        if (state.closing || ignored) return@detectDragGestures
                        val moved = if (geometry.column) {
                            -drag.y / rowPx
                        } else {
                            var delta = angleTo(change.position) - angleTo(change.previousPosition)
                            if (delta > PI) delta -= 2 * PI.toFloat() else if (delta < -PI) delta += 2 * PI.toFloat()
                            delta / geometry.step
                        }
                        state.position += moved
                        val elapsed = max((change.uptimeMillis - change.previousUptimeMillis) / 1000f, 1f / 240f)
                        state.velocity = 0.6f * state.velocity + 0.4f * moved / elapsed
                    }
                }
                // last: takes ring touches first
                .pointerInput(geometry) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (state.closing || !overBracket(down.position)) return@awaitEachGesture
                        down.consume()
                        var at = down.position
                        var lifted = false
                        withTimeoutOrNull(HOLD_MS) {
                            do {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                at = change.position
                                lifted = !change.pressed
                            } while (!lifted && (at - down.position).getDistance() <= viewConfiguration.touchSlop)
                        }
                        if (lifted) {
                            state.land(groupNear(angleTo(at)))
                            return@awaitEachGesture
                        }
                        beginFold(angleTo(down.position))
                        try {
                            while (true) {
                                state.moveFold(-angleTo(at))
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                                at = change.position
                            }
                        } finally {
                            state.endFold()
                            haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                        }
                    }
                }
        ) {
            if (hole != null) {
                drawScrim(hole, wobble(), SCRIM * scrimAlpha())
            } else {
                val lit = if (state.closing) 1f else ((state.clock - lampDelay) / LAMP_RISE).coerceIn(0f, 1f)
                val inside = Color.Black.copy(alpha = SCRIM * (1 - lit))
                drawRect(
                    Brush.radialGradient(
                        0f to inside,
                        1f / LIGHT_FEATHER to inside,
                        1f to Color.Black.copy(alpha = SCRIM),
                        center = item.center + wobble(),
                        radius = geometry.lightRadius,
                    ),
                    alpha = scrimAlpha(),
                )
            }
        }

        val infoTop = safe.calculateTopPadding()
        val wheelReach = geometry.ring + with(density) { bracketNameDepth.toPx() }
        val infoRegion = with(density) {
            if (geometry.beside) {
                val near = safe.calculateLeftPadding(LayoutDirection.Ltr).toPx()
                val far = constraints.maxWidth - safe.calculateRightPadding(LayoutDirection.Ltr).toPx()
                val wheelEdge = geometry.hub.x - geometry.side * (wheelReach + 24.dp.toPx())
                val bottom = constraints.maxHeight - safe.calculateBottomPadding().toPx()
                if (geometry.side > 0) Rect(near, infoTop.toPx(), wheelEdge, bottom) else Rect(wheelEdge, infoTop.toPx(), far, bottom)
            } else {
                val wheelTop = geometry.hub.y - wheelReach * sin(geometry.ringHigh)
                Rect(0f, infoTop.toPx(), constraints.maxWidth.toFloat(), wheelTop - 24.dp.toPx())
            }
        }
        FanPanel(state, entries, infoRegion, { if (state.closing) scrimAlpha() else ((state.clock - 0.06f) / 0.22f).coerceIn(0f, 1f) * (1f - state.back) }) { tool ->
            if (state.closing) return@FanPanel
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            state.dismiss(entries.all.indexOfFirst { it.tool == tool && it.leg == null }.takeIf { it >= 0 })
            onOpen(tool)
        }

        FanLabels(spokes, labelLength)

        Canvas(Modifier.fillMaxSize()) {
            val presence = when {
                state.closing -> 1 - easeIn(state.clock / FOLD_DURATION)
                else -> min((state.clock / FLY_DURATION).coerceIn(0f, 1f), 1 - easeIn(state.back))
            }
            val fold = state.fold
            val active = entries.groupAt(state.selected)
            // far ends wait beyond the edge
            val low = geometry.ringLow - 3 * geometry.step
            val high = geometry.ringHigh + 3 * geometry.step
            entries.groups.indices.forEach { index ->
                val (first, last) = entries.offsets(index, state.position)
                val row = spokes.rowAngle(index)
                val halfRow = geometry.rowStep * 0.4f
                val openTop = (spokes.offsetAngle(first) + BRACKET_INSET * geometry.step).coerceIn(low, high)
                val openBottom = (spokes.offsetAngle(last) - BRACKET_INSET * geometry.step).coerceIn(low, high)
                val top = openTop + (row + halfRow - openTop) * fold
                val bottom = openBottom + (row - halfRow - openBottom) * fold
                val shownTop = min(top, geometry.ringHigh)
                val shownBottom = max(bottom, geometry.ringLow)
                val span = shownTop - shownBottom
                if (span <= 0.1f * geometry.step) return@forEach
                val need = names[index].angle(geometry.ring, this.density)
                val resting = if (span <= need) (shownTop + shownBottom) / 2 else min(shownTop - need / 2, max(shownBottom + need / 2, 0f))
                drawBracket(
                    BracketPlace(
                        geometry.hub, geometry.ring - 16.dp.toPx() * (1 - presence), geometry.side, shownTop, shownBottom,
                        topOpen = top > geometry.ringHigh + 0.0001f, bottomOpen = bottom < geometry.ringLow - 0.0001f,
                        nameAngle = resting + (row - resting) * fold, nameAlpha = max(fold, min(1f, span / need).let { it * it * it }),
                        fold = fold, active = index == active, held = state.foldDrag != null, alpha = presence,
                    ),
                    names[index],
                )
            }
        }
    }
}

/** The scrim's black, with the light round a bottom item cut out and feathered; drawn at [origin]. */
private class LightHole(val image: ImageBitmap, val origin: Offset)

// blurred once
private fun lightHole(item: Rect, density: Density): LightHole = with(density) {
    val pool = item.inflate(columnLightMargin.toPx())
    val bounds = pool.inflate((columnLightFeather * 3).toPx())
    val bitmap = Bitmap.createBitmap(ceil(bounds.width).toInt(), ceil(bounds.height).toInt(), Bitmap.Config.ALPHA_8)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        maskFilter = BlurMaskFilter(columnLightFeather.toPx(), BlurMaskFilter.Blur.NORMAL)
    }
    android.graphics.Canvas(bitmap).apply {
        drawColor(android.graphics.Color.BLACK)
        translate(-bounds.left, -bounds.top)
        drawRoundRect(pool.left, pool.top, pool.right, pool.bottom, pool.height / 2, pool.height / 2, paint)
    }
    LightHole(bitmap.asImageBitmap(), bounds.topLeft)
}

private fun DrawScope.drawScrim(hole: LightHole, by: Offset, alpha: Float) {
    val left = (hole.origin.x + by.x).roundToInt().toFloat()
    val top = (hole.origin.y + by.y).roundToInt().toFloat()
    val right = left + hole.image.width
    val bottom = top + hole.image.height
    fun shade(x0: Float, y0: Float, x1: Float, y1: Float) {
        if (x1 > x0 && y1 > y0) drawRect(Color.Black, Offset(x0, y0), Size(x1 - x0, y1 - y0), alpha)
    }
    shade(0f, 0f, size.width, top)
    shade(0f, top, left, bottom)
    shade(right, top, size.width, bottom)
    shade(0f, bottom, size.width, size.height)
    drawImage(hole.image, Offset(left, top), alpha, colorFilter = ColorFilter.tint(Color.Black))
}

/** Where the wheel's labels are. The layers read it, so a moving fan is not recomposed. */
private class FanSpokes(val state: FanState, val entries: FanEntries, val geometry: FanGeometry, private val window: Size, density: Density) {
    private val count = entries.all.size.toFloat()
    private val slotPx = with(density) { symbolSlot.toPx() }
    private val spokePx = with(density) { slotPx + geometry.type.length + 10.dp.toPx() }
    private val halfRow = with(density) { (rowHeight / 2).toPx() }
    private val flyInPx = with(density) { flyIn.toPx() }
    private val slidePx = with(density) { selectedSlide.toPx() }
    private val gapPx = with(density) { selectedTextGap.toPx() }
    private val margin = with(density) { screenMargin.toPx() }
    private val bracketPx = with(density) { bracketRoom.toPx() }
    private val edgeFade = if (geometry.column) EDGE_FADE_ROWS * geometry.step else EDGE_FADE

    val inReach by derivedStateOf {
        if (state.fold >= 0.98f) emptyList() else entries.all.indices.filter { !entries.all[it].isHeader && (fromEdge(angle(it)) > 0 || focus(it) > 0) }
    }

    fun offsetAngle(offset: Float) = (offset + SELECTED_GAP * offset.coerceIn(-1f, 1f)) * geometry.step

    fun rowAngle(group: Int) = state.topRow - group * geometry.rowStep

    private fun offset(index: Int) = (state.position - index).IEEErem(count)

    fun focus(index: Int) = max(0f, 1 - abs(offset(index)))

    private fun angle(index: Int): Float {
        val open = offsetAngle(offset(index))
        return open + (rowAngle(entries.groupAt(index)) - open) * state.fold
    }

    private fun fromEdge(angle: Float) = min(angle - geometry.low, geometry.high - angle)

    /** Label room before the ring and the screen edges, less the selected name's inset. */
    fun labelRoom(index: Int): Float {
        val angle = angle(index)
        val across = ((if (geometry.side > 0) geometry.hub.x else window.width - geometry.hub.x) - margin) / max(cos(angle), 0.01f)
        val edge = ((if (angle < 0) window.height - geometry.hub.y else geometry.hub.y) - margin) / max(abs(sin(angle)), 0.01f)
        return max(0f, min(across, edge) - geometry.radius - slotPx - bracketPx - (gapPx + slidePx) * focus(index))
    }

    fun nameShift(index: Int) = -gapPx * focus(index) * geometry.side

    fun GraphicsLayerScope.place(index: Int) {
        val offset = offset(index)
        val focus = focus(index)
        val angle = angle(index)
        val picked = state.picked
        val flight: Float
        var presence: Float
        when {
            picked != null -> {
                val away = abs((index - picked).toFloat().IEEErem(count))
                val delay = if (away == 0f) PICK_HOLD else min(away, FADE_REACH) * FADE_STAGGER
                flight = 1f
                presence = 1 - easeIn((state.clock - delay) / FADE_DURATION)
            }
            state.closing -> {
                flight = 1 - easeIn(state.clock / FOLD_DURATION)
                presence = (flight * 1.6f).coerceIn(0f, 1f)
            }
            else -> {
                flight = min(easeOutBack((state.clock - abs(offset) * FLY_STAGGER) / FLY_DURATION), 1 - easeIn(state.back))
                presence = (flight * 1.6f).coerceIn(0f, 1f)
            }
        }
        val group = entries.groupAt(index)
        val distance = max(DIM_FLOOR, 1 - DIM_PER_SPOKE * abs(offset)) * if (group == entries.groupAt(state.selected)) 1f else OTHER_GROUP_DIM
        val edge = (fromEdge(angle) / edgeFade).coerceIn(0f, 1f)
        if (index == picked) presence /= max(max(focus, edge * distance), 0.01f)
        val open = 1 - state.fold
        // the column slides rows in from the side; the wheel spins and grows them out of the hub
        val turn = if (geometry.column) angle else angle + (1 - min(flight, 1f)) * 0.7f
        val scale = if (geometry.column) 1f else max(flight, 0.001f)
        val inner = if (geometry.column) geometry.radius - (flyInPx * (1 - flight) - slidePx * focus) else (geometry.radius + slidePx * focus) * scale
        val x = geometry.hub.x - geometry.side * inner * cos(turn)
        val y = geometry.hub.y - inner * sin(turn)
        translationX = (if (geometry.side > 0) x - spokePx else x).roundToInt().toFloat()
        translationY = (y - halfRow).roundToInt().toFloat()
        rotationZ = geometry.side * Math.toDegrees(turn.toDouble()).toFloat()
        transformOrigin = TransformOrigin(if (geometry.side > 0) 1f else 0f, 0.5f)
        scaleX = scale
        scaleY = scale
        alpha = (presence * max(focus, edge * distance)).coerceIn(0f, 1f) * open * open
    }
}

@Composable
private fun FanLabels(spokes: FanSpokes, labelLength: Dp) {
    spokes.inReach.forEach { index -> key(index) { Spoke(spokes, index, labelLength) } }
}

/** The panel over [region]: the selected tool, or the category held in the folded stack. */
@Composable
private fun FanPanel(state: FanState, entries: FanEntries, region: Rect, alpha: () -> Float, onOpen: (Tool) -> Unit) {
    val selected by remember(state) { derivedStateOf { state.selected } }
    val shown = entries.all[selected].tool
    val held = entries.groups[entries.groupAt(selected)].takeIf { state.foldDrag != null }
    val content = when {
        held != null -> FanInfoContent("Tools ${(held.first..held.last).count { entries.all[it].tool != null }}", held.title, null, held.icon, null)
        shown != null -> FanInfoContent(shown.category.title, shown.name, shown.description, shown.icon, shown.alsoTry)
        else -> return
    }
    with(LocalDensity.current) {
        if (region.width < 200.dp.toPx() || region.height < 100.dp.toPx()) return
        FanInfo(
            content,
            Modifier
                .offset { IntOffset(region.left.roundToInt(), region.top.roundToInt()) }
                .size(region.width.toDp(), region.height.toDp())
                .graphicsLayer { this.alpha = alpha() },
            onOpen,
        )
    }
}

private data class FanGeometry(
    val hub: Offset,
    val low: Float,
    val high: Float,
    val step: Float,
    val radius: Float,
    // 1: the fan opens to the left of a right-hand item; -1 mirrored
    val side: Float,
    val column: Boolean,
    val beside: Boolean,
    val lightRadius: Float,
    val type: FanType,
    // the brackets' radius, and its part on screen
    val ring: Float,
    val ringLow: Float,
    val ringHigh: Float,
    val rowStep: Float,
)

// width per px of font size
private val unitWidths = HashMap<String, Float>()
private val unitSize = 100.sp

/** dt-ios FanType: the label styles. The rest names set the length in px; a selected name fits it on two lines. */
private class FanType(val rest: TextStyle, val selected: TextStyle, val length: Float, private val selectedLength: Float, private val widths: (String, TextStyle) -> Float) {
    fun size(focus: Float) = rest.fontSize.value + (selected.fontSize.value - rest.fontSize.value) * focus

    /** A name's rest width, its selected width, and its selected text, broken in two where one line is too long. */
    fun label(name: String): Triple<Float, Float, String> {
        val whole = widths(name, selected)
        val (broken, wide) = if (whole > selectedLength) wrap(name) { widths(it, selected) } else name to whole
        return Triple(widths(name, rest), wide, broken)
    }

    companion object {
        fun fit(room: Float, extra: Float, density: Density, measurer: TextMeasurer): FanType = with(density) {
            fun width(text: String, style: TextStyle): Float {
                val unit = unitWidths.getOrPut("${style.fontWeight?.weight}/$text") {
                    measurer.measure(text, style.copy(fontSize = unitSize), softWrap = false, maxLines = 1).size.width / unitSize.toPx()
                }
                return unit * style.fontSize.toPx()
            }
            val rest = listOf(15, 14, 13, 12).map { restStyle.copy(fontSize = it.sp) }
            val bold = listOf(25, 23, 21, 20, 18, 17, 16).map { restStyle.copy(fontSize = it.sp, fontWeight = FontWeight.Bold) }
            val names = tools.map { it.name }
            val longest = names.maxOf { width(it, rest.first()) } / rest.first().fontSize.toPx()
            val restFit = rest.firstOrNull { longest * it.fontSize.toPx() <= room } ?: rest.last()
            val length = min(room, longest * restFit.fontSize.toPx() + extra)
            val selectedLength = length - selectedInset.toPx()
            val widest = names.maxOf { name -> wrap(name) { width(it, bold.first()) }.second } / bold.first().fontSize.toPx()
            val boldFit = bold.firstOrNull { widest * it.fontSize.toPx() <= selectedLength } ?: bold.last()
            FanType(restFit, boldFit, length, selectedLength, ::width)
        }

        /** The most even break of [name] over two lines, and its width. */
        private fun wrap(name: String, width: (String) -> Float): Pair<String, Float> {
            val words = name.split(' ')
            return (1 until words.size).map { at -> words.take(at).joinToString(" ") to words.drop(at).joinToString(" ") }
                .map { (first, second) -> "$first\n$second" to max(width(first), width(second)) }
                .minByOrNull { it.second } ?: (name to width(name))
        }
    }
}

// ponytail: no press squash on the touched spoke
@Composable
private fun Spoke(spokes: FanSpokes, index: Int, labelLength: Dp) {
    val c = DelphiDark
    val entry = spokes.entries.all[index]
    val type = spokes.geometry.type
    val name = entry.name.orEmpty()
    val icon = entry.icon
    val mirrored = spokes.geometry.side < 0
    val (restWidth, selectedWidth, broken) = remember(name, type) { type.label(name) }
    // layer scales between steps
    val step by remember(spokes) { derivedStateOf { (spokes.focus(index) * FOCUS_STEPS).roundToInt() } }
    val near = step / FOCUS_STEPS.toFloat()
    Box(Modifier.size(symbolSlot + labelLength, rowHeight).graphicsLayer { with(spokes) { place(index) } }) {
        Text(
            if (near > 0.5f) broken else name,
            style = lerp(type.rest, type.selected, near),
            color = lerp(c.foreground, c.primary, near),
            textAlign = if (mirrored) TextAlign.Start else TextAlign.End,
            maxLines = 2,
            softWrap = false,
            overflow = TextOverflow.Visible,
            modifier = Modifier
                .offset(x = if (mirrored) symbolSlot + 4.dp else 0.dp)
                .width(labelLength - 4.dp)
                .fillMaxHeight()
                .wrapContentSize(if (mirrored) Alignment.CenterStart else Alignment.CenterEnd, unbounded = true)
                .graphicsLayer {
                    val focus = spokes.focus(index)
                    val fit = (spokes.labelRoom(index) / max(1f, restWidth + (selectedWidth - restWidth) * focus)).coerceAtMost(1f)
                    val between = type.size(focus) / type.size(near)
                    scaleX = fit * between
                    scaleY = fit * between
                    translationX = spokes.nameShift(index)
                    alpha = max(focus, ((fit - 0.5f) / 0.15f).coerceIn(0f, 1f))
                    transformOrigin = TransformOrigin(if (mirrored) 0f else 1f, 0.5f)
                },
        )
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = lerp(c.mutedForeground, c.primary, near),
                modifier = Modifier
                    .offset(x = if (mirrored) 2.dp else labelLength + 2.dp, y = 5.dp)
                    .size(30.dp)
                    .padding(5.dp)
                    .graphicsLayer {
                        val focus = spokes.focus(index)
                        scaleX = 1 + 0.4f * focus
                        scaleY = 1 + 0.4f * focus
                    },
            )
        }
    }
}

/** What the panel shows: the selected tool, or the category held in the folded stack. */
private data class FanInfoContent(val kicker: String, val title: String, val detail: String?, @param:DrawableRes val icon: Int, val alsoTry: Tool?)

// dt-ios Shell/FanInfoView.swift: kicker, name and description over the drifting symbol
@Composable
private fun FanInfo(content: FanInfoContent, modifier: Modifier, onOpen: (Tool) -> Unit) {
    val c = DelphiDark
    BoxWithConstraints(modifier) {
        val tier = when {
            maxHeight >= 320.dp -> 2
            maxHeight >= 230.dp -> 1
            else -> 0
        }
        val nameSize = listOf(23, 29, 38)[tier].sp
        val inset = listOf(16, 22, 28)[tier].dp
        val painter = rememberVectorPainter(pencil(content.icon))
        val drift = rememberDrift(PATTERN_TILE_MS) { true }
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val tile = patternTile.toPx()
            val glyph = patternSymbol.toPx()
            val shift = -drift.floatValue * tile
            val tint = ColorFilter.tint(Color.White)
            // no offscreen layer
            tiles(tile, spare = 1) { x, y, _, _, _ ->
                val out = (Offset(x + shift, y + shift) - center).getDistance() / (size.maxDimension / 2)
                val alpha = 0.1f * ((1f - out) / 0.6f).coerceIn(0f, 1f)
                if (alpha > 0f) translate(x + shift - glyph / 2, y + shift - glyph / 2) { with(painter) { draw(Size(glyph, glyph), alpha, tint) } }
            }
        }
        Crossfade(content, animationSpec = tween(180), label = "info", modifier = Modifier.align(Alignment.CenterStart)) { shown ->
            Column(Modifier.padding(inset), verticalArrangement = Arrangement.spacedBy(if (tier > 0) 6.dp else 3.dp)) {
                Text(shown.kicker.uppercase(), style = kicker, color = c.primary)
                Text(
                    shown.title,
                    style = restStyle.copy(fontSize = nameSize, fontWeight = FontWeight.Bold),
                    color = c.foreground,
                    maxLines = if (tier > 0) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (shown.detail != null) {
                    Spacer(Modifier.height(if (tier > 0) 4.dp else 2.dp))
                    Text(
                        shown.detail,
                        style = if (tier > 0) CanonText.body else CanonText.body.copy(fontSize = 12.sp),
                        color = c.mutedForeground,
                        maxLines = if (tier == 2) 4 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                shown.alsoTry?.let { AlsoTry(it, onOpen) }
            }
        }
    }
}

@Composable
private fun AlsoTry(tool: Tool, onOpen: (Tool) -> Unit) {
    val c = DelphiDark
    Text("Also try".uppercase(), style = kicker, color = c.mutedForeground, modifier = Modifier.padding(top = 12.dp))
    Row(
        Modifier
            .canonClickable { onOpen(tool) }
            .background(c.card)
            .border(CanonMetrics.hairline, c.border)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(pencil(tool.icon), contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp))
        Text(tool.name, style = CanonText.bodySemibold, color = c.foreground)
        Icon(pencil(R.drawable.pencil_chevron_right), contentDescription = null, tint = c.mutedForeground, modifier = Modifier.size(12.dp))
    }
}
